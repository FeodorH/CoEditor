
:- module(punctuation, [punctuation_corrections/2]).
:- use_module(library(pcre)).

punctuation_corrections(Text, Corrected) :-
    normalize_spaces(Text, S1),
    fix_punctuation_spacing(S1, S2),
    capitalize_sentences(S2, S2a),
    fix_sentence_spacing(S2a, S3),
    fix_conjunction_commas(S3, S4),
    fix_introductory_commas(S4, S5),
    trim_line_ends(S5, Corrected).

% --------------------------------------------------
% Whitespace
% --------------------------------------------------

normalize_spaces(Text, Corrected) :-
    % Collapse repeated horizontal whitespace.
    re_replace("[ \\t]{2,}"/g, " ", Text, Corrected).

trim_line_ends(Text, Corrected) :-
    re_replace("[ \\t]+(?=\\n|$)"/g, "", Text, Corrected).

% --------------------------------------------------
% Punctuation spacing
% --------------------------------------------------

fix_punctuation_spacing(Text, Corrected) :-
    % Remove spaces before punctuation.
    re_replace("[ \\t]+([,.!?;:])"/g, "$1", Text, S1),

    % Add a space after comma, semicolon and colon.
    re_replace("([,;:])(?=\\S)"/g, "$1 ", S1, S2),

    % Add a space after sentence punctuation before uppercase letters.
    % Supports both Cyrillic and Latin.
    % Add a space after sentence punctuation before any letter.
    re_replace("([.!?])(?=[А-Яа-яЁёA-Za-z])"/g,
               "$1 ", S2, Corrected).

% --------------------------------------------------
% Sentence spacing
% --------------------------------------------------

fix_sentence_spacing(Text, Corrected) :-
    % Add a space after closing quote/bracket before a word.
    re_replace("([)\\]»”\\x22])(?=[А-Яа-яЁёA-Za-z])"/g,
               "$1 ", Text, S1),

    % Remove spaces after opening quotes/brackets.
    re_replace("([«(\\[\\x22]) +"/g,
               "$1", S1, Corrected).

% --------------------------------------------------
% Conjunctions
% --------------------------------------------------

fix_conjunction_commas(Text, Corrected) :-
                re_replace("([^,;:.!?]) +но"/g,
                           "$1, но", Text, S1),
                re_replace("([^,;:.!?]) +однако"/g,
                           "$1, однако", S1, Corrected).

% --------------------------------------------------
% Introductory words
% --------------------------------------------------

fix_introductory_commas(Text, Corrected) :-
                                   % Comma before introductory words.
                                   re_replace(
                                       "([^,;:.!?]) +(конечно|вероятно|возможно|например)",
                                       "$1, $2", Text, S1),
                               
                                   re_replace(
                                       "([^,;:.!?]) +(к сожалению|к счастью)",
                                       "$1, $2", S1, S2),
                               
                                   % Comma after introductory words.
                                   re_replace(
                                       "(конечно|вероятно|возможно|например|к сожалению|к счастью) +([А-Яа-яЁёA-Za-z])",
                                       "$1, $2", S2, Corrected).

% --------------------------------------------------
% Capitalize sentence beginnings
% --------------------------------------------------

capitalize_sentences(Text, Corrected) :-
    string_codes(Text, Codes),
    capitalize_codes(Codes, false, Result),
    string_codes(Corrected, Result).

capitalize_codes([], _, []).

capitalize_codes([C|Rest], _, [C|Result]) :-
    memberchk(C, [46, 33, 63]), !,
    capitalize_codes(Rest, true, Result).

capitalize_codes([C|Rest], true, [C|Result]) :-
    code_type(C, space), !,
    capitalize_codes(Rest, true, Result).

capitalize_codes([C|Rest], true, [Upper|Result]) :-
    char_code(Char, C),
    char_type(Char, lower), !,
    upcase_atom(Char, UpperAtom),
    atom_codes(UpperAtom, [Upper]),
    capitalize_codes(Rest, false, Result).

capitalize_codes([C|Rest], true, [C|Result]) :-
    !,
    capitalize_codes(Rest, false, Result).

capitalize_codes([C|Rest], false, [C|Result]) :-
    capitalize_codes(Rest, false, Result).
