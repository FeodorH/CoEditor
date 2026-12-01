
:- begin_tests(server).

:- use_module('../src/server').


sample_request(_{
    request_id: "req-001",
    document_id: 15,
    base_version: 7,
    text: "Hello World",
    operations: [
        _{
            operation_id: "op-001",
            document_id: 15,
            user_id: 1,
            base_version: 7,
            type: "insert",
            position: 0,
            delete_length: 0,
            insert_text: "Привет "
        }
    ]
}).


test(valid_request) :-
    sample_request(Request),

    process_request(Request, Response),

    get_dict(request_id, Response, "req-001"),
    get_dict(status, Response, "ok"),

    get_dict(result, Response, Data),
    get_dict(merged_text, Data, "Привет Hello World"),

    get_dict(
        processed_operation_ids,
        Data,
        ["op-001"]
    ).


test(invalid_version) :-
    sample_request(Request),

    put_dict(
        base_version,
        Request,
        8,
        InvalidRequest
    ),

    process_request(InvalidRequest, Response),

    get_dict(status, Response, "error"),
    get_dict(error, Response, Error),
    get_dict(code, Error, "invalid_request").


test(missing_text) :-
    sample_request(Request),

    del_dict(
        text,
        Request,
        _,
        InvalidRequest
    ),

    process_request(InvalidRequest, Response),

    get_dict(error, Response, Error),
    get_dict(code, Error, "invalid_request").


test(conflicting_operations) :-
    sample_request(Request),

    get_dict(operations, Request, [Operation]),

    put_dict(
        operation_id,
        Operation,
        "op-002",
        SecondOperation
    ),

    put_dict(
        insert_text,
        SecondOperation,
        "Другой вариант",
        UpdatedOperation
    ),

    put_dict(
        operations,
        Request,
        [Operation, UpdatedOperation],
        ConflictRequest
    ),

    process_request(ConflictRequest, Response),

    get_dict(status, Response, "ok"),
    get_dict(result, Response, Data),

    get_dict(conflicts, Data, [Conflict]),
    get_dict(operation_ids, Conflict, OperationIds),

    assertion(length(OperationIds, 2)).


test(invalid_position) :-
    sample_request(Request),

    get_dict(operations, Request, [Operation]),

    put_dict(
        position,
        Operation,
        100,
        InvalidOperation
    ),

    put_dict(
        operations,
        Request,
        [InvalidOperation],
        InvalidRequest
    ),

    process_request(InvalidRequest, Response),

    get_dict(status, Response, "error"),
    get_dict(error, Response, Error),
    get_dict(code, Error, "position_out_of_range").


:- end_tests(server).
