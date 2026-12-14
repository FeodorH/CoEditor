
:- module(coeditor_agent, [main/0]).

:- use_module(library(http/websocket)).
:- use_module(library(uuid)).
:- use_module(protocol).

main :-
    env_url(URL),
    format(user_error, '[agent] WebSocket URL: ~w~n', [URL]),
    reconnect(URL).

env_url(URL) :-
    ( getenv('COEDITOR_WS_URL', URL0), URL0 \= ''
    -> URL = URL0
    ;  URL = 'ws://app:8081'
    ).

reconnect(URL) :-
    catch(run_connection(URL), Error,
          print_message(error, Error)),
    sleep(2),
    reconnect(URL).

run_connection(URL) :-
    format(user_error, '[agent] Подключение...~n', []),
    http_open_websocket(URL, WebSocket, []),
    setup_call_cleanup(
        register_agent(WebSocket),
        receive_loop(WebSocket),
        catch(ws_close(WebSocket, 1000, "agent reconnect"), _, true)
    ).

register_agent(WebSocket) :-
    uuid(RequestId),
    Request = _{
        type: "bot.register",
        request_id: RequestId,
        payload: _{}
    },
    ws_send(WebSocket, json(Request)),
    format(user_error, '[agent] Регистрация отправлена.~n', []).

receive_loop(WebSocket) :-
    ws_receive(WebSocket, Frame, [format(json)]),
    (   Frame.opcode == close
    ->  throw(error(connection_closed, _))
    ;   process_message(WebSocket, Frame.data),
        receive_loop(WebSocket)
    ).

process_message(WebSocket, Message) :-
    handle_message(Message, Action),
    (   Action = resolve(DocumentId, ConflictId, Resolution)
    ->  uuid(RequestId),
        make_resolve_request(
            RequestId,
            DocumentId,
            ConflictId,
            Resolution,
            Request
        ),
        ws_send(WebSocket, json(Request)),
        string_length(Resolution, Length),
        format(user_error,
               '[agent] Отправлено разрешение конфликта ~w документа ~w (~d символов).~n',
               [ConflictId, DocumentId, Length])
    ;   true
    ).
