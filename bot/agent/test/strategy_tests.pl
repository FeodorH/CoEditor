:- begin_tests(strategy).
:- use_module('../src/strategy').

test(single_variant) :-
    resolve_conflict(_{original_text:"old", variants:[_{text:"new"}]}, "new").

test(multiple_variants_preserved) :-
    resolve_conflict(_{original_text:"old", variants:[_{text:"A"}, _{text:"B"}]},
                     "A\n\nB").

test(duplicate_variants_removed) :-
    resolve_conflict(_{original_text:"old", variants:[_{text:"A"}, _{text:"A"}]}, "A").

test(no_variants_uses_original) :-
    resolve_conflict(_{original_text:"old", variants:[]}, "old").

:- end_tests(strategy).
