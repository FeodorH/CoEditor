:- use_module(library(http/websocket)).
:- use_module(library(http/json)).
:- use_module(library(uuid)).
:- use_module(library(readutil)).
:- use_module(library(thread)).
:- use_module(library(lists)).
:- use_module(state).
:- use_module(manager).
:- use_module(grammar).
:- use_module(morphology).
:- use_module(library(time)).

:- dynamic waiter/2.
:- dynamic own_op/2.
:- dynamic active_ws/2.

env_num(Name, Default, Value) :-
    ( getenv(Name, S), atom_number(S, N), N > 0 -> Value=N ; Value=Default ).

ws_url(URL) :-
    ( getenv('COEDITOR_WS_URL', URL) -> true ; URL='ws://127.0.0.1:8081' ).

main :-
    ws_url(URL),
    env_num('COEDITOR_DISCOVERY_INTERVAL', 10, Discovery),
    env_num('COEDITOR_IDLE_SECONDS', 5, Idle),
    env_num('COEDITOR_REQUEST_TIMEOUT', 15, Timeout),
    format("GrammarBot: ~w; discovery ~w sec; idle ~w sec~n", [URL,Discovery,Idle]),
    start_morphology,
    setup_call_cleanup(
      true,
      ( thread_create(discovery_loop(URL, Idle, Discovery, Timeout), _, [detached(true)]),
        thread_get_message(_)
      ),
      ( stop_all_workers, stop_morphology )).

discovery_loop(URL, Idle, Interval, Timeout) :-
    catch(discovery_session(URL, Idle, Interval, Timeout), E,
            print_message(error, E)),
    sleep(2),
    discovery_loop(URL, Idle, Interval, Timeout).

% A persistent service WebSocket is used only for document discovery.
discovery_session(URL, Idle, Interval, Timeout) :-
    http_open_websocket(URL, WS, []),
    setup_call_cleanup(
      true,
      ( request_sync(WS, "session.join",
                     _{nickname:"GrammarBot-Discovery"}, Timeout, _),
        discovery_poll_loop(WS, URL, Idle, Interval, Timeout)
      ),
      catch(ws_close(WS, 1000, "discovery closed"), _, true)).

discovery_poll_loop(WS, URL, Idle, Interval, Timeout) :-
    discover(WS, URL, Idle, Timeout),
    sleep(Interval),
    discovery_poll_loop(WS, URL, Idle, Interval, Timeout).

discover(WS, URL, Idle, Timeout) :-
    request_sync(WS, "document.list", _{}, Timeout, Reply),
    ( get_dict(documents, Reply, Docs) -> true ; Docs=[] ),
    findall(Id, (member(D,Docs), get_dict(id,D,Id)), Ids),
    forall(member(Doc,Docs),
      ( get_dict(id,Doc,Id),
        ensure_worker(Id, document_loop(URL, Id, Idle, Timeout))
      )),
    findall(Old, (worker(Old,_), \+ memberchk(Old,Ids)), Missing),
    remove_missing_workers(Ids),
    maplist(remove_document, Missing).

document_loop(URL, Id, Idle, Timeout) :-
    catch(document_session(URL, Id, Idle, Timeout), E,
          document_session_error(E, Id)),
    sleep(2),
    document_loop(URL, Id, Idle, Timeout).

document_session_error(document_removed, _) :- !, throw(document_removed).
document_session_error(Error, Id) :-
    print_message(warning, Error),
    remove_document(Id).

document_session(URL, Id, Idle, Timeout) :-
    format(string(Nick), "GrammarBot-~w", [Id]),
    http_open_websocket(URL, WS, []),
    assertz(active_ws(Id, WS)),
    setup_call_cleanup(
      true,
      ( request_sync(WS, "session.join", _{nickname:Nick}, Timeout, _),
        request_sync(WS, "document.open", _{document_id:Id}, Timeout, Open),
        get_dict(document, Open, Doc), get_dict(content, Doc, Text),
        get_dict(revision, Open, Revision),
        init_document(Id, Text, Revision),
        thread_create(scheduler_loop(WS, Id, Idle, Timeout), Scheduler, [detached(true)]),
        catch(event_loop(WS, Id), E, (catch(thread_signal(Scheduler, throw(stop_scheduler)),_,true), throw(E)))
      ),
      ( retractall(active_ws(Id, WS)),
        retractall(own_op(Id, _)),
        catch(ws_close(WS, 1000, "worker closed"), _, true)
      )).

% Initial requests are sent before the event reader is started. Ignore unsolicited
% events (notably connection.established) and correlate by request_id.
request_sync(WS, Type, Payload, Timeout, Reply) :-
        uuid(RequestIdAtom),
        atom_string(RequestId, RequestIdAtom),
        ws_send(WS, json(_{type:Type, request_id:RequestId, payload:Payload})),
        get_time(Start),
        receive_matching(WS, RequestId, Timeout, Start, Reply),
        format(user_error, "GrammarBot OK: ~w~n", [Type]).

json_text_equal(Value, Expected) :-
    (   string(Value)
    ->  Value == Expected
    ;   atom(Value)
    ->  atom_string(Value, Expected)
    ).

json_request_id_equal(Value, Expected) :-
    (   string(Value)
    ->  Value == Expected
    ;   atom(Value)
    ->  atom_string(Value, Expected)
    ).

text_value_string(Value, String) :-
    (   string(Value)
    ->  String = Value
    ;   atom(Value)
    ->  atom_string(Value, String)
    ).

same_request_id(A, B) :-
    text_value_string(A, SA),
    text_value_string(B, SB),
    SA == SB.

receive_matching(WS, RequestId, Timeout, Start, Reply) :-
    get_time(Now),
    Elapsed is Now - Start,
    Remaining is Timeout - Elapsed,
    (   Remaining =< 0
    ->  throw(error(ws_request_timeout(RequestId), _))
    ;   true
    ),
    catch(
        call_with_time_limit(Remaining, receive_json(WS, Message)),
        time_limit_exceeded,
        throw(error(ws_request_timeout(RequestId), _))
    ),
    (   get_dict(type, Message, MsgType) -> true ; MsgType = missing ),
    (   get_dict(request_id, Message, MsgId) -> true ; MsgId = missing ),
    format(user_error, "GrammarBot RX: type=~q request_id=~q~n",
           [MsgType, MsgId]),
    (   text_value_string(MsgType, "response"),
        same_request_id(MsgId, RequestId)
    ->  response_payload(Message, Reply)
    ;   receive_matching(WS, RequestId, Timeout, Start, Reply)
    ).
		

response_payload(Message, Reply) :-
    format(user_error, "GrammarBot RESPONSE: ~q~n", [Message]),
    get_dict(status, Message, Status),
    text_value_string(Status, StatusString),
    (   StatusString == "ok",
        get_dict(payload, Message, Reply)
    ->  format(user_error, "GrammarBot RESPONSE OK: ~q~n", [Reply])
    ;   get_dict(error, Message, Error)
    ->  throw(error(coeditor_request_failed(Error), _))
    ;   throw(error(invalid_coeditor_response(Message), _))
    ).

receive_json(WS, Message) :-
    ws_receive(WS, Frame, [format(json)]),
    (   get_dict(opcode, Frame, text)
    ->  get_dict(data, Frame, Message)
    ;   get_dict(opcode, Frame, close)
    ->  throw(error(websocket_closed, _))
    ;   receive_json(WS, Message)
    ).

% One reader owns ws_receive for the entire live session. It dispatches
% responses to their waiting thread and applies operation events immediately.
event_loop(WS, Id) :-
    receive_json(WS, Message),
    dispatch_incoming(WS, Id, Message),
    event_loop(WS, Id).

dispatch_incoming(_, _, Message) :-
        get_dict(type, Message, Type),
        json_text_equal(Type, "response"), !,
        (   get_dict(request_id, Message, RequestId),
            waiter(RequestId, Queue)
        ->  thread_send_message(Queue, response(Message))
        ;   true
        ).
    
    dispatch_incoming(_, Id, Message) :-
        get_dict(type, Message, Type),
        json_text_equal(Type, "document.operation"), !,
        get_dict(payload, Message, Payload),
        (   get_dict(op_id, Payload, OpId),
            retract(own_op(Id, OpId))
        ->  apply_event(Id, Payload, own)
        ;   apply_event(Id, Payload, external)
        ).
dispatch_incoming(_, _, _). % connection/presence events do not reset debounce

% Live requests never read from the socket. The sole event loop receives the
% matching response, so incoming edits are not blocked by debounce or analysis.
request_live(WS, Type, Payload, Timeout, Reply) :-
          uuid(RequestIdAtom),
          atom_string(RequestId, RequestIdAtom),
          message_queue_create(Queue),
          setup_call_cleanup(
              assertz(waiter(RequestId, Queue)),
              ( with_mutex(ws_send_lock,
                  ws_send(WS, json(_{
                      type:Type,
                      request_id:RequestId,
                      payload:Payload
                  }))),
                ( thread_get_message(Queue, response(Message), [timeout(Timeout)]) ->
                    response_payload(Message, Reply),
                    format(user_error,
                           "GrammarBot LIVE OK: ~w ~q~n",
                           [Type, Reply])
                ; throw(error(ws_request_timeout(RequestId), _))
                )
              ),
              ( retractall(waiter(RequestId, _)),
                message_queue_destroy(Queue)
              )
          ).

scheduler_loop(WS, Id, Idle, Timeout) :-
    sleep(0.1),
    ( catch(scheduler_tick(WS, Id, Idle, Timeout), E,
            print_message(warning, E)) -> true ; true ),
    scheduler_loop(WS, Id, Idle, Timeout).


scheduler_tick(WS, Id, Idle, Timeout) :-
    snapshot(Id, _, Text, Revision, Generation, Scheduled),
    format(user_error,
           "~n[GRAMMAR] TICK doc=~w scheduled=~q revision=~w generation=~w~n",
           [Id, Scheduled, Revision, Generation]),
    ( Scheduled == true ->
        get_time(Now),
        snapshot_last_change(Id, Last),
        Elapsed is Now - Last,
        format(user_error,
               "[GRAMMAR] IDLE doc=~w elapsed=~2f required=~w~n",
               [Id, Elapsed, Idle]),
        ( Elapsed >= Idle ->
            claim_check(Id, Generation),
            format(user_error,
                   "[GRAMMAR] CHECK doc=~w text=~q~n",
                   [Id, Text]),
            catch(grammar_corrections(Text, Corrected), E,
                  (print_message(warning, E), Corrected=Text)),
            format(user_error,
                   "[GRAMMAR] RESULT doc=~w corrected=~q~n",
                   [Id, Corrected]),
            snapshot(Id, _, Latest, LatestRevision, LatestGeneration, _),
            ( LatestGeneration =:= Generation,
              LatestRevision =:= Revision,
              Latest == Text,
              Corrected \== Text ->
                format(user_error,
                       "[GRAMMAR] CHANGE DETECTED doc=~w~n", [Id]),
                send_correction(WS, Id, Text, Corrected, Revision, Timeout)
            ; format(user_error,
                     "[GRAMMAR] SKIP doc=~w generation=~w/~w revision=~w/~w same_text=~q~n",
                     [Id, Generation, LatestGeneration,
                      Revision, LatestRevision, Latest == Text])
            )
        ; true
        )
    ; true
    ).


snapshot_last_change(Id, Last) :-
    last_change(Id, Last).


send_correction(WS, Id, Old, New, Revision, Timeout) :-
        diff_operation(Old, New, PosCP, DelCP, Insert),
        utf16_offset(Old, PosCP, Pos16),
        utf16_length(Old, PosCP, DelCP, Del16),
    
        uuid(OpIdAtom),
        atom_string(OpId, OpIdAtom),
        assertz(own_op(Id, OpId)),
    
        Payload = _{
            document_id:Id,
            op_id:OpId,
            base_revision:Revision,
            position:Pos16,
            delete_length:Del16,
            insert_text:Insert
        },
    
        request_live(WS, "document.edit", Payload, Timeout, Reply),
        get_dict(revision, Reply, NewRevision),
        update_after_bot(Id, New, NewRevision, _),
    
        % Move the bot cursor to the end of the corrected fragment.
        string_length(Insert, InsertCP),
        CursorCP is PosCP + InsertCP,
        utf16_offset(New, CursorCP, Cursor16),
    
        CursorPayload = _{
            document_id:Id,
            anchor:Cursor16,
            head:Cursor16,
            revision:NewRevision
        },
    
        request_live(WS, "presence.cursor", CursorPayload, Timeout, _),
        format("[GRAMMAR] CURSOR doc=~w position=~w revision=~w~n",
               [Id, Cursor16, NewRevision]).

:- initialization(main, main).
