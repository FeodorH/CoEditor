
:- begin_tests(merge).

:- use_module('../src/merge').


% --------------------------------------------------
% Вспомогательные предикаты
% --------------------------------------------------

make_insert(Id, Position, Text, _{
    operation_id: Id,
    document_id: 1,
    user_id: 1,
    base_version: 1,
    type: "insert",
    position: Position,
    delete_length: 0,
    insert_text: Text
}).

make_delete(Id, Position, Length, _{
    operation_id: Id,
    document_id: 1,
    user_id: 1,
    base_version: 1,
    type: "delete",
    position: Position,
    delete_length: Length,
    insert_text: ""
}).


% --------------------------------------------------
% Успешное слияние
% --------------------------------------------------

test(single_insert) :-
    make_insert("a", 0, "Hello ", A),
    merge_document("World", [A], ok(Data)),
    get_dict(merged_text, Data, "Hello World"),
    get_dict(processed_operation_ids, Data, ["a"]),
    get_dict(independent_operation_ids, Data, ["a"]),
    get_dict(conflicted_operation_ids, Data, []),
    get_dict(conflicts, Data, []).


test(single_delete) :-
    make_delete("a", 0, 6, A),
    merge_document("Hello World", [A], ok(Data)),
    get_dict(merged_text, Data, "World").


test(independent_operations) :-
    make_insert("a", 0, "A", A),
    make_insert("b", 5, "B", B),
    merge_document("Hello", [A, B], ok(Data)),
    get_dict(merged_text, Data, "AHelloB"),
    get_dict(processed_operation_ids, Data, ["a", "b"]),
    get_dict(independent_operation_ids, Data, ["a", "b"]),
    get_dict(conflicted_operation_ids, Data, []),
    get_dict(conflicts, Data, []).


test(operations_applied_from_end) :-
    make_insert("a", 0, "Start ", A),
    make_insert("b", 5, " End", B),
    merge_document("Hello", [A, B], ok(Data)),
    get_dict(merged_text, Data, "Start Hello End").


test(insert_at_document_end) :-
    make_insert("a", 5, "!", A),
    merge_document("Hello", [A], ok(Data)),
    get_dict(merged_text, Data, "Hello!").


% --------------------------------------------------
% Конфликты
% --------------------------------------------------

test(two_conflicting_inserts) :-
    make_insert("a", 0, "First", A),
    make_insert("b", 0, "Second", B),

    merge_document("", [A, B], ok(Data)),

    get_dict(merged_text, Data, Result),
    assertion(string(Result)),

    sub_string(Result, _, _, _, "<<<<<<< CONFLICT"),
    sub_string(Result, _, _, _, "[operation: a]"),
    sub_string(Result, _, _, _, "[operation: b]"),
    sub_string(Result, _, _, _, "First"),
    sub_string(Result, _, _, _, "Second"),

    get_dict(processed_operation_ids, Data, ["a", "b"]),
    get_dict(independent_operation_ids, Data, []),
    get_dict(conflicted_operation_ids, Data, ["a", "b"]),

    get_dict(conflicts, Data, [Conflict]),
    get_dict(group_id, Conflict, 1),
    get_dict(position, Conflict, 0),
    get_dict(original_text, Conflict, ""),
    get_dict(operation_ids, Conflict, ["a", "b"]),

    get_dict(variants, Conflict, Variants),
    assertion(length(Variants, 2)).


test(group_of_three) :-
    make_insert("a", 0, "First", A),
    make_insert("b", 0, "Second", B),
    make_insert("c", 0, "Third", C),

    merge_document("", [A, B, C], ok(Data)),

    get_dict(conflicted_operation_ids, Data, Ids),
    assertion(length(Ids, 3)),

    get_dict(conflicts, Data, [Conflict]),
    get_dict(variants, Conflict, Variants),
    assertion(length(Variants, 3)).


test(separate_conflict_groups) :-
    make_insert("a", 0, "A", A),
    make_insert("b", 0, "B", B),
    make_insert("c", 5, "C", C),
    make_insert("d", 5, "D", D),

    merge_document("Hello", [A, B, C, D], ok(Data)),

    get_dict(conflicts, Data, Conflicts),
    assertion(length(Conflicts, 2)),

    get_dict(conflicted_operation_ids, Data, ConflictIds),
    assertion(length(ConflictIds, 4)).


test(independent_and_conflicting_operations) :-
    make_insert("a", 0, "Start ", A),
    make_insert("b", 5, "First", B),
    make_insert("c", 5, "Second", C),

    merge_document("Hello", [A, B, C], ok(Data)),

    get_dict(independent_operation_ids, Data, ["a"]),
    get_dict(conflicted_operation_ids, Data, ["b", "c"]),
    get_dict(processed_operation_ids, Data, ["a", "b", "c"]).


% --------------------------------------------------
% Ошибки
% --------------------------------------------------

test(group_too_large) :-
    make_delete("a", 0, 5, A),
    make_delete("b", 1, 5, B),
    make_delete("c", 2, 5, C),
    make_delete("d", 3, 5, D),

    merge_document(
        "0123456789",
        [A, B, C, D],
        error(Error)
    ),

    get_dict(code, Error, "group_too_large"),
    get_dict(details, Error, Details),

    get_dict(max_group_size, Details, 3),
    get_dict(actual_group_size, Details, 4),

    get_dict(operation_ids, Details, Ids),
    assertion(length(Ids, 4)).


test(position_out_of_range) :-
    make_delete("a", 8, 5, A),

    merge_document(
        "Hello",
        [A],
        error(Error)
    ),

    get_dict(code, Error, "position_out_of_range"),
    get_dict(details, Error, Details),

    get_dict(operation_id, Details, "a"),
    get_dict(position, Details, 8),
    get_dict(document_length, Details, 5).


test(invalid_input) :-
    merge_document(
        "Hello",
        [],
        error(Error)
    ),

    get_dict(code, Error, "invalid_input").


:- end_tests(merge).
