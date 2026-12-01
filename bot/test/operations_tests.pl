
:- begin_tests(operations).

:- use_module('../src/operations').


sample_insert(_{
    operation_id: "op-001",
    document_id: 15,
    user_id: 1,
    base_version: 7,
    type: "insert",
    position: 0,
    delete_length: 0,
    insert_text: "Привет"
}).

sample_delete(_{
    operation_id: "op-002",
    document_id: 15,
    user_id: 2,
    base_version: 7,
    type: "delete",
    position: 6,
    delete_length: 5,
    insert_text: ""
}).


test(valid_insert) :-
    sample_insert(Op),
    validate_operation(Op, ok).


test(valid_delete) :-
    sample_delete(Op),
    validate_operation(Op, ok).


test(invalid_negative_position) :-
    sample_insert(Op),
    put_dict(position, Op, -1, InvalidOp),
    validate_operation(InvalidOp, error(invalid_operation)).


test(apply_insert) :-
    sample_insert(Op),
    apply_operation("Hello World", Op, Result),
    assertion(Result == "ПриветHello World").


test(apply_delete) :-
    sample_delete(Op),
    apply_operation("Hello World", Op, Result),
    assertion(Result == "Hello ").


test(out_of_range) :-
    sample_insert(Op),
    put_dict(position, Op, 100, InvalidOp),
    apply_operation("Hello", InvalidOp, Result),
    assertion(Result == error(position_out_of_range)).


test(empty_batch) :-
    validate_batch([], error(empty_batch)).


test(valid_batch) :-
    sample_insert(Op1),
    sample_delete(Op2),
    validate_batch([Op1, Op2], ok).


:- end_tests(operations).
