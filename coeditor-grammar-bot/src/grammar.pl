:- module(grammar, [grammar_corrections/2]).
:- use_module(punctuation).
:- use_module(morphology).
:- use_module(library(pcre)).

grammar_corrections(Text, Corrected) :-
    punctuation_corrections(Text, Punctuated),
    spelling_preserving_layout(Punctuated, SpellingFixed),
    agreement_pass(SpellingFixed, Corrected).

% Split the text into Russian word tokens and untouched separator runs.
% This lets the rule inspect adjacent adjective+noun pairs without rebuilding
% whitespace, punctuation, Latin text, or line breaks.
agreement_pass(Text, Corrected) :-
    string_codes(Text, Codes),
    text_segments(Codes, Segments),
    agreement_segments(Segments, FixedSegments),
   segments_text(FixedSegments, Corrected).

text_segments([], []).
text_segments([C|Cs], [word(Word)|Rest]) :-
    russian_letter(C), !,
    take_russian([C|Cs], Word, Tail),
    text_segments(Tail, Rest).
text_segments([C|Cs], [sep(Separator)|Rest]) :-
    take_non_russian([C|Cs], Separator, Tail),
    text_segments(Tail, Rest).

take_russian([C|Cs], [C|Ws], Rest) :-
    russian_letter(C), !,
    take_russian(Cs, Ws, Rest).
take_russian(Rest, [], Rest).

take_non_russian([C|Cs], [C|Ws], Rest) :-
    \+ russian_letter(C), !,
    take_non_russian(Cs, Ws, Rest).
take_non_russian(Rest, [], Rest).

agreement_segments([word(Adj), sep(Sep), word(Noun)|Rest],
                   [word(FixedAdj), sep(Sep), word(Noun)|FixedRest]) :-
    whitespace_codes(Sep),
    !,
    agreement_correction(Adj, Noun, FixedAdj),
    agreement_segments(Rest, FixedRest).
agreement_segments([Part|Rest], [Part|FixedRest]) :-
    agreement_segments(Rest, FixedRest).
agreement_segments([], []).

whitespace_codes([C|Cs]) :-
    memberchk(C, [9, 10, 13, 32]),
    whitespace_codes_rest(Cs).
whitespace_codes_rest([]).
whitespace_codes_rest([C|Cs]) :-
    memberchk(C, [9, 10, 13, 32]),
    whitespace_codes_rest(Cs).

segments_text([], "").
segments_text([word(Codes)|Rest], Text) :-
    string_codes(Part, Codes),
    segments_text(Rest, Tail),
    string_concat(Part, Tail, Text).
segments_text([sep(Codes)|Rest], Text) :-
    string_codes(Part, Codes),
    segments_text(Rest, Tail),
    string_concat(Part, Tail, Text).

agreement_correction(AdjCodes, NounCodes, FixedAdjCodes) :-
    string_codes(Adj, AdjCodes),
    string_codes(Noun, NounCodes),

    ( catch(morph_analyze(Adj, AdjAnalyses), E1,
            (format(user_error, "[GRAMMAR] ADJ ANALYZE ERROR: ~q~n", [E1]), fail))
    -> format(user_error, "[GRAMMAR] ADJ ~q: ~q~n", [Adj, AdjAnalyses])
    ;  format(user_error, "[GRAMMAR] ADJ ANALYZE FAILED: ~q~n", [Adj]), fail
    ),

    ( catch(morph_analyze(Noun, NounAnalyses), E2,
            (format(user_error, "[GRAMMAR] NOUN ANALYZE ERROR: ~q~n", [E2]), fail))
    -> format(user_error, "[GRAMMAR] NOUN ~q: ~q~n", [Noun, NounAnalyses])
    ;  format(user_error, "[GRAMMAR] NOUN ANALYZE FAILED: ~q~n", [Noun]), fail
    ),

    ( best_analysis(AdjAnalyses, "ADJF", AdjAnalysis)
    -> true
    ;  format(user_error, "[GRAMMAR] NO ADJF ANALYSIS: ~q~n", [Adj]), fail
    ),

    ( best_analysis(NounAnalyses, "NOUN", NounAnalysis)
    -> true
    ;  format(user_error, "[GRAMMAR] NO NOUN ANALYSIS: ~q~n", [Noun]), fail
    ),

    get_dict(grammemes, AdjAnalysis, AdjGrammemesRaw),
    get_dict(grammemes, NounAnalysis, NounGrammemesRaw),
    
    maplist(grammar_text_atom, AdjGrammemesRaw, AdjGrammemes),
    maplist(grammar_text_atom, NounGrammemesRaw, NounGrammemes),

    format(user_error, "[GRAMMAR] GRAMMEMES adj=~q noun=~q~n",
           [AdjGrammemes, NounGrammemes]),

    ( agreement_matches(AdjGrammemes, NounGrammemes) ->
        format(user_error, "[GRAMMAR] ALREADY MATCHES~n", []),
        FixedAdjCodes = AdjCodes
    ; noun_target_grammemes(NounGrammemes, Target),
      format(user_error, "[GRAMMAR] INFLECT TARGET: ~q~n", [Target]),
      ( catch(morph_inflect(Adj, Target, Forms), E3,
              (format(user_error, "[GRAMMAR] INFLECT ERROR: ~q~n", [E3]), fail))
      -> format(user_error, "[GRAMMAR] INFLECT FORMS: ~q~n", [Forms])
      ;  format(user_error, "[GRAMMAR] INFLECT FAILED~n", []), fail
      ),
      Forms = [Suggestion],
      Suggestion \= Adj,
      string_codes(Suggestion, FixedAdjCodes),
      format(user_error, "[GRAMMAR] SUGGESTION: ~q -> ~q~n",
             [Adj, Suggestion])
    ), !.

agreement_correction(AdjCodes, _, AdjCodes).

best_analysis(Analyses, Pos, Best) :-
            grammar_text_atom(Pos, PosAtom),
            findall(Score-Analysis,
              ( member(Analysis, Analyses),
                get_dict(pos, Analysis, AnalysisPos),
                grammar_text_atom(AnalysisPos, AnalysisPosAtom),
                AnalysisPosAtom == PosAtom,
                get_dict(score, Analysis, Score),
                ( PosAtom == 'ADJF'
                -> Score >= 0.45
                ;  Score >= 0.60
                )
              ), Pairs),
            Pairs \= [],
            keysort(Pairs, Sorted),
            last(Sorted, _-Best),
            !.

grammar_text_atom(Value, Atom) :-
    atom(Value), !,
    Atom = Value.
grammar_text_atom(Value, Atom) :-
    string(Value), !,
    atom_string(Atom, Value).
grammar_text_atom(Value, Atom) :-
    is_list(Value),
    string_codes(String, Value),
    atom_string(Atom, String).

agreement_matches(Adj, Noun) :-
    member(Number, [sing, plur]),
    memberchk(Number, Adj),
    memberchk(Number, Noun),
    member(Case, [nomn, gent, datv, accs, ablt, loct]),
    memberchk(Case, Adj),
    memberchk(Case, Noun),
    ( Number == plur
    ; member(Gender, [masc, femn, neut]),
      memberchk(Gender, Adj),
      memberchk(Gender, Noun)
    ).

noun_target_grammemes(Noun, Target) :-
    member(Number, [sing, plur]),
    memberchk(Number, Noun),
    member(Case, [nomn, gent, datv, accs, ablt, loct]),
    memberchk(Case, Noun),
    ( Number == plur -> Target = [Number, Case]
    ; member(Gender, [masc, femn, neut]),
      memberchk(Gender, Noun),
      Target = [Number, Gender, Case]
    ), !.

spelling_preserving_layout(Text, Corrected) :-
    string_codes(Text, Codes),
    spelling_codes(Codes, Fixed),
    string_codes(Corrected, Fixed).

spelling_codes([], []).
spelling_codes([C|Cs], Fixed) :-
    russian_letter(C), !,
    take_russian([C|Cs], WordCodes, Rest),
    string_codes(Word, WordCodes),
    correct_word(Word, CorrectedWord),
    string_codes(CorrectedWord, FixedCodes),
    spelling_codes(Rest, Tail),
    append(FixedCodes, Tail, Fixed).
spelling_codes([C|Cs], [C|Fs]) :-
    spelling_codes(Cs, Fs).

russian_letter(C) :-
    (C >= 0'а, C =< 0'я ; C =:= 0'ё ; C >= 0'А, C =< 0'Я ; C =:= 0'Ё).

correct_word(Word, Fixed) :-
    ( re_match("^[а-яё]{4,}$", Word),
      catch(spell_suggestion(Word, Suggestion), _, fail),
      Suggestion \= Word
    -> Fixed = Suggestion
    ; Fixed = Word
    ).
