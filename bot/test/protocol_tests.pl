
:- begin_tests(protocol).

:- use_module('../src/protocol').


test(decode_valid_json) :-
    decode_message(
        "{\"request_id\":\"req-001\",\"version\":7}",
        ok(Message)
    ),
    assertion(get_dict(request_id, Message, "req-001")),
    assertion(get_dict(version, Message, 7)).


test(decode_invalid_json) :-
    decode_message("{invalid json}", Result),
    assertion(Result == error(invalid_json)).


test(decode_non_object_json) :-
    decode_message("[1,2,3]", Result),
    assertion(Result == error(invalid_json)).


test(encode_message) :-
    encode_message(
        _{
            request_id: "req-001",
            status: "ok"
        },
        ok(Json)
    ),
    decode_message(Json, ok(Message)),
    assertion(get_dict(request_id, Message, "req-001")),
    assertion(get_dict(status, Message, "ok")).


test(read_message) :-
    open_string(
        "{\"request_id\":\"req-001\"}\n",
        Stream
    ),
    read_message(Stream, ok(Message)),
    close(Stream),
    assertion(get_dict(request_id, Message, "req-001")).


test(read_end_of_stream) :-
    open_string("", Stream),
    read_message(Stream, Result),
    close(Stream),
    assertion(Result == error(end_of_stream)).


test(read_empty_message) :-
    open_string("\n", Stream),
    read_message(Stream, Result),
    close(Stream),
    assertion(Result == error(empty_message)).


test(write_message) :-
    with_output_to(
        string(Output),
        (
            current_output(Stream),
            write_message(
                Stream,
                _{
                    request_id: "req-001",
                    status: "ok"
                }
            )
        )
    ),
    sub_string(Output, 0, _, 1, JsonLine),
    decode_message(JsonLine, ok(Message)),
    assertion(get_dict(status, Message, "ok")).

:- end_tests(protocol).
