
:- module(server, [
    start_server/1,
    process_request/2
]).

:- use_module(library(socket)).
:- use_module(operations).
:- use_module(merge).
:- use_module(protocol).


% --------------------------------------------------
% Запуск TCP-сервера
% --------------------------------------------------

start_server(Port) :-
    tcp_socket(Socket),
    tcp_setopt(Socket, reuseaddr),
    tcp_bind(Socket, Port),
    tcp_listen(Socket, 5),

    format("Prolog worker listening on port ~w~n", [Port]),

    accept_loop(Socket).


accept_loop(Socket) :-
    tcp_accept(Socket, ClientSocket, _),

    thread_create(
        handle_client(ClientSocket),
        _,
        [detached(true)]
    ),

    accept_loop(Socket).


% --------------------------------------------------
% Обработка клиентского подключения
% --------------------------------------------------

handle_client(ClientSocket) :-
    setup_call_cleanup(
        tcp_open_socket(ClientSocket, In, Out),

        (
            set_stream(In, encoding(utf8)),
            set_stream(Out, encoding(utf8)),
            handle_messages(In, Out)
        ),

        (
            catch(close(In), _, true),
            catch(close(Out), _, true)
        )
    ).


handle_messages(In, Out) :-
    read_message(In, ReadResult),

    (
        ReadResult = error(end_of_stream)
    ->
        true
    ;
        make_response(ReadResult, Response),

        catch(
            write_message(Out, Response),
            _,
            true
        ),

        handle_messages(In, Out)
    ).


% --------------------------------------------------
% Формирование ответа на сообщение
% --------------------------------------------------

make_response(ok(Request), Response) :-
    process_request(Request, Response).

make_response(error(Error), _{
    status: "error",
    error: _{
        code: "protocol_error",
        details: _{
            reason: Error
        }
    }
}).


% --------------------------------------------------
% Основная обработка запроса
% --------------------------------------------------

process_request(Request, Response) :-
    get_request_id(Request, RequestId),

    (
        valid_request(Request)
    ->
        get_dict(text, Request, Text),
        get_dict(operations, Request, Operations),

        catch(
            merge_document(Text, Operations, MergeResult),
            _,
            MergeResult = error(_{
                code: "internal_error",
                details: _{}
            })
        ),

        build_response(
            RequestId,
            MergeResult,
            Response
        )
    ;
        Response = _{
            request_id: RequestId,
            status: "error",
            error: _{
                code: "invalid_request",
                details: _{}
            }
        }
    ).


% --------------------------------------------------
% Проверка входящего запроса
% --------------------------------------------------

valid_request(Request) :-
    is_dict(Request),

    get_dict(request_id, Request, RequestId),
    string(RequestId),
    string_length(RequestId, RequestIdLength),
    RequestIdLength > 0,

    get_dict(document_id, Request, DocumentId),
    valid_identifier(DocumentId),

    get_dict(base_version, Request, BaseVersion),
    integer(BaseVersion),
    BaseVersion >= 0,

    get_dict(text, Request, Text),
    string(Text),

    get_dict(operations, Request, Operations),
    is_list(Operations),

    validate_batch(Operations, Validation),
    Validation == ok,

    operations_match_request(
        Operations,
        DocumentId,
        BaseVersion
    ).


valid_identifier(Value) :-
    integer(Value),
    !.

valid_identifier(Value) :-
    string(Value),
    string_length(Value, Length),
    Length > 0.


operations_match_request([], _, _).

operations_match_request(
    [Operation | Rest],
    DocumentId,
    BaseVersion
) :-
    get_dict(document_id, Operation, DocumentId),
    get_dict(base_version, Operation, BaseVersion),

    operations_match_request(
        Rest,
        DocumentId,
        BaseVersion
    ).


% --------------------------------------------------
% Получение request_id
% --------------------------------------------------

get_request_id(Request, RequestId) :-
    (
        is_dict(Request),
        get_dict(request_id, Request, Id),
        string(Id)
    ->
        RequestId = Id
    ;
        RequestId = ""
    ).


% --------------------------------------------------
% Формирование ответа сервера
% --------------------------------------------------

build_response(
    RequestId,
    ok(Data),
    _{
        request_id: RequestId,
        status: "ok",
        result: Data
    }
).

build_response(
    RequestId,
    error(ErrorData),
    _{
        request_id: RequestId,
        status: "error",
        error: ErrorData
    }).
