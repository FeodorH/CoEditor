:- module(state, [init_document/3, apply_event/2, apply_event/3, snapshot/5, snapshot/6,
                  update_after_bot/4, claim_check/2, utf16_replace/5,
                  diff_operation/5, utf16_offset/3, utf16_length/4,
                  remove_document/1, last_change/2]).
:- use_module(library(lists)).
:- dynamic doc/7.

% doc(Id, Previous, Current, Revision, Generation, LastChange, Scheduled)
init_document(Id, Text, Revision) :-
    get_time(Now),
    with_mutex(doc_state,
      ( retractall(doc(Id,_,_,_,_,_,_)),
        assertz(doc(Id, none, Text, Revision, 0, Now, true))
      )).

remove_document(Id) :-
    with_mutex(doc_state, retractall(doc(Id,_,_,_,_,_,_))).

snapshot(Id, Previous, Current, Revision, Generation) :-
    snapshot(Id, Previous, Current, Revision, Generation, _).

snapshot(Id, Previous, Current, Revision, Generation, Scheduled) :-
    with_mutex(doc_state,
      doc(Id, Previous, Current, Revision, Generation, _, Scheduled)).

last_change(Id, Last) :-
    with_mutex(doc_state, doc(Id, _, _, _, _, Last, _)).

apply_event(Id, P) :- apply_event(Id, P, external).

apply_event(Id, P, Origin) :-
    get_dict(revision, P, Revision),
    get_dict(position, P, Pos16),
    get_dict(delete_length, P, Del16),
    get_dict(insert_text, P, Insert),
    with_mutex(doc_state,
      ( doc(Id, _, Old, OldRev, Gen0, Last0, _),
        ( Revision =< OldRev -> true
        ; (Revision =\= OldRev+1 ->
              throw(error(document_revision_gap(OldRev, Revision), _))
          ; true),
          utf16_replace(Old, Pos16, Del16, Insert, New),
          Gen is Gen0+1,
          ( Origin == own -> Last=Last0, Scheduled= false
          ; get_time(Last), Scheduled=true
          ),
          retractall(doc(Id,_,_,_,_,_,_)),
          assertz(doc(Id, Old, New, Revision, Gen, Last, Scheduled))
        )
      )).


claim_check(Id, Generation) :-
    with_mutex(doc_state,
      ( doc(Id, P, C, R, Generation, Last, true) ->
          retractall(doc(Id,_,_,_,_,_,_)),
          assertz(doc(Id, P, C, R, Generation, Last, false))
      ; fail
      )).

update_after_bot(Id, NewText, NewRevision, NewGeneration) :-
    with_mutex(doc_state,
      ( doc(Id, _, Old, Revision0, Gen0, _, _),
        ( Revision0 >= NewRevision ->
            NewGeneration=Gen0
        ; get_time(Now), NewGeneration is Gen0+1,
          retractall(doc(Id,_,_,_,_,_,_)),
          assertz(doc(Id, Old, NewText, NewRevision, NewGeneration, Now, false))
        )
      )).

utf16_replace(Text, Pos16, Del16, Insert, New) :-
        integer(Pos16),
        integer(Del16),
        Pos16 >= 0,
        Del16 >= 0,
        string_codes(Text, Codes),
        utf16_to_cp(Codes, Pos16, Start),
        End16 is Pos16 + Del16,
        utf16_to_cp(Codes, End16, End),
        length(Prefix, Start),
        append(Prefix, Rest, Codes),
        Drop is End - Start,
        length(Removed, Drop),
        append(Removed, Suffix, Rest),
        string_codes(PreS, Prefix),
        string_codes(SufS, Suffix),
        string_concat(PreS, Insert, T),
        string_concat(T, SufS, New).

utf16_to_cp(Codes, Units, Index) :-
        integer(Units),
        Units >= 0,
        utf16_walk(Codes, Units, 0, Index).
    
    utf16_walk(_, 0, I, I) :- !.
    
    utf16_walk([C|Cs], Units, I0, I) :-
        code_units(C, N),
        Units >= N,
        !,
        Remaining is Units - N,
        I1 is I0 + 1,
        utf16_walk(Cs, Remaining, I1, I).

utf16_offset(Text, CPIndex, Units) :-
    string_codes(Text, Codes),
    integer(CPIndex), CPIndex >= 0,
    length(Prefix, CPIndex), append(Prefix, _, Codes),
    maplist(code_units, Prefix, Ns), sum_list(Ns, Units).
utf16_length(Text, Start, Count, Units) :-
    string_codes(Text, Codes),
    integer(Start), integer(Count), Start >= 0, Count >= 0,
    length(Prefix, Start), append(Prefix, Rest, Codes),
    length(Part, Count), append(Part, _, Rest),
    maplist(code_units, Part, Ns), sum_list(Ns, Units).
code_units(C, 2) :- C > 65535, !.
code_units(_, 1).

diff_operation(Old, New, Pos, Del, Insert) :-
    string_codes(Old, A), string_codes(New, B),
    common_prefix(A, B, Prefix, ARest, BRest),
    reverse(ARest, RA), reverse(BRest, RB),
    common_prefix(RA, RB, SuffixRev, _, _),
    length(Prefix, Pos),
    length(SuffixRev, Suffix),
    length(A, LA), Del is LA-Pos-Suffix,
    length(B, LB), InsertLen is LB-Pos-Suffix,
    length(InsertCodes, InsertLen), append(InsertCodes, _, BRest),
    string_codes(Insert, InsertCodes).

common_prefix([X|Xs], [X|Ys], [X|Ps], AR, BR) :- !,
    common_prefix(Xs, Ys, Ps, AR, BR).
common_prefix(A, B, [], A, B).
