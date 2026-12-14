:- begin_tests(grammar_bot_state).
:- use_module(src/state).
:- use_module(src/punctuation).

test(utf16_replace_emoji) :-
    utf16_replace("A😀B", 1, 2, "X", Result),
    assertion(Result == "AXB").

test(utf16_offset_after_emoji) :-
    utf16_offset("A😀Б", 2, Units),
    assertion(Units =:= 3).

test(utf16_length_emoji) :-
    utf16_length("A😀Б", 1, 1, Units),
    assertion(Units =:= 2).

test(diff_minimal_insert) :-
    diff_operation("abc", "abXc", Pos, Del, Insert),
    assertion(Pos =:= 2),
    assertion(Del =:= 0),
    assertion(Insert == "X").

test(diff_replace_around_emoji) :-
    diff_operation("A😀Б", "A😃Б", Pos, Del, Insert),
    assertion(Pos =:= 1),
    assertion(Del =:= 1),
    assertion(Insert == "😃").

test(punctuation_keeps_decimal) :-
    punctuation_corrections("Значение 3.14 готово.", Result),
    assertion(sub_string(Result, _, _, _, "3.14")).

test(punctuation_adds_comma_space) :-
    punctuation_corrections("Привет,мир!", Result),
    assertion(Result == "Привет, мир!").


test(own_operation_does_not_schedule_recheck) :-
    init_document(own_doc, "abc", 0),
    apply_event(own_doc, _{revision:1, position:1, delete_length:1, insert_text:"B"}, own),
    snapshot(own_doc, _, "aBc", 1, _, false),
    remove_document(own_doc).

test(external_operation_schedules_check) :-
    init_document(external_doc, "abc", 0),
    apply_event(external_doc, _{revision:1, position:1, delete_length:1, insert_text:"B"}, external),
    snapshot(external_doc, _, "aBc", 1, _, true),
    remove_document(external_doc).

test(revision_gap_is_rejected, [throws(error(document_revision_gap(0, 2), _))]) :-
    init_document(gap_doc, "abc", 0),
    apply_event(gap_doc, _{revision:2, position:1, delete_length:0, insert_text:"x"}, external).

test(initial_state_and_claim) :-
    init_document(test_doc, "Текст", 0),
    snapshot(test_doc, _, "Текст", 0, Gen, true),
    claim_check(test_doc, Gen),
    snapshot(test_doc, _, "Текст", 0, Gen, false),
    remove_document(test_doc).

:- end_tests(grammar_bot_state).
