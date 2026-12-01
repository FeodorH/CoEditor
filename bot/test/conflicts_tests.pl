
:- begin_tests(conflicts).

:- use_module('../src/conflicts').

% Создание тестовой операции.
make_op(Id, Position, DeleteLength, InsertText, _{
    operation_id: Id,
    document_id: 1,
    user_id: 1,
    base_version: 1,
    type: "replace",
    position: Position,
    delete_length: DeleteLength,
    insert_text: InsertText
}).

test(same_position_inserts) :-
    make_op("a", 5, 0, "Hello", A),
    make_op("b", 5, 0, "World", B),
    assertion(conflict_pair(A, B)).

test(overlapping_ranges) :-
    make_op("a", 5, 5, "", A),
    make_op("b", 8, 4, "", B),
    assertion(conflict_pair(A, B)).

test(non_overlapping_ranges) :-
    make_op("a", 0, 3, "", A),
    make_op("b", 5, 2, "", B),
    assertion(\+ conflict_pair(A, B)).

test(insert_inside_deleted_range) :-
    make_op("a", 5, 0, "X", A),
    make_op("b", 3, 5, "", B),
    assertion(conflict_pair(A, B)).

test(insert_at_range_end_is_independent) :-
    make_op("a", 8, 0, "X", A),
    make_op("b", 3, 5, "", B),
    assertion(\+ conflict_pair(A, B)).

test(group_of_three) :-
    make_op("a", 0, 5, "", A),
    make_op("b", 2, 5, "", B),
    make_op("c", 4, 5, "", C),
    once(detect_conflicts([A, B, C], Groups, Independent)),
    assertion(Groups = [conflict_group(_)]),
    assertion(Independent == []).

test(group_larger_than_limit) :-
    make_op("a", 0, 5, "", A),
    make_op("b", 2, 5, "", B),
    make_op("c", 4, 5, "", C),
    make_op("d", 6, 5, "", D),
    detect_conflicts([A, B, C, D], Groups, Independent),
    assertion(Groups = [group_too_large(_)]),
    assertion(Independent == []).

test(independent_operations) :-
    make_op("a", 0, 2, "", A),
    make_op("b", 5, 2, "", B),
    once(detect_conflicts([A, B], Groups, Independent)),
    assertion(Groups == []),
    assertion(length(Independent, 2)).

test(separate_conflict_groups) :-
    make_op("a", 0, 5, "", A),
    make_op("b", 2, 5, "", B),
    make_op("c", 20, 5, "", C),
    make_op("d", 22, 5, "", D),
    once(detect_conflicts([A, B, C, D], Groups, Independent)),
    assertion(length(Groups, 2)),
    assertion(Independent == []).

:- end_tests(conflicts).
