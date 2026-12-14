:- module(strategy, [resolve_conflict/2]).

/*
 * Детерминированная стратегия.
 * Все уникальные варианты сохраняются в итоговом тексте в исходном порядке.
 * Если вариантов нет, используется original_text.
 * Это гарантирует выдачу результата, но не гарантирует семантически идеальное
 * слияние противоречащих друг другу формулировок.
 */

resolve_conflict(Conflict, Resolution) :-
    get_dict(variants, Conflict, Variants0),
    ( is_list(Variants0) -> Variants = Variants0 ; Variants = [] ),
    findall(Text,
            ( member(Variant, Variants),
              get_dict(text, Variant, Text0),
              text_string(Text0, Text),
              Text \= ""
            ),
            Texts0),
    unique_preserving_order(Texts0, Texts),
    ( Texts = []
    -> ( get_dict(original_text, Conflict, Original0),
         text_string(Original0, Original)
       -> Resolution = Original
       ;  Resolution = ""
       )
    ;  atomics_to_string(Texts, "\n\n", Resolution)
    ).

text_string(Value, String) :-
    ( string(Value) -> String = Value
    ; atom(Value) -> atom_string(Value, String)
    ; number(Value) -> number_string(Value, String)
    ; String = ""
    ).

unique_preserving_order([], []).
unique_preserving_order([Head|Tail], Result) :-
    ( memberchk(Head, Tail)
    -> unique_preserving_order(Tail, Result)
    ;  Result = [Head|Rest],
       unique_preserving_order(Tail, Rest)
    ).
