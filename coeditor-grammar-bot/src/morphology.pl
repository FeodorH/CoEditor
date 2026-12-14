:- module(morphology, [start_morphology/0, stop_morphology/0,
                       morph_analyze/2, morph_inflect/3, spell_suggestion/2]).
:- use_module(library(process)).
:- use_module(library(http/json)).
:- use_module(library(readutil)).
:- dynamic helper/3.

start_morphology :-
    source_file(morphology:start_morphology, File),
    file_directory_name(File, Src),
    file_directory_name(Src, Root),
    directory_file_path(Root, 'morph/service.py', Script),
    process_create(path(python3), [Script],
        [stdin(pipe(In)), stdout(pipe(Out)), stderr(null), process(Pid)]),
    set_stream(In, encoding(utf8)),
    set_stream(Out, encoding(utf8)),
    assertz(helper(Pid, In, Out)).

stop_morphology :-
    ( retract(helper(Pid, In, Out)) ->
        catch(close(In), _, true),
        catch(close(Out), _, true),
        catch(process_kill(Pid, term), _, true)
    ; true ).

request(Dict, Reply) :-
    helper(_, In, Out),
    with_mutex(morph_helper,
      ( json_write_dict(In, Dict, [width(0)]),
        nl(In), flush_output(In),
        read_line_to_string(Out, Line),
        ( Line == end_of_file -> throw(error(helper_stopped, _))
        ; atom_string(A, Line), atom_json_dict(A, Reply, [])
        )
      )).

morph_analyze(Word, Analyses) :-
    request(_{action:"analyze", word:Word}, Reply),
    ( get_dict(analyses, Reply, Analyses) -> true ; Analyses=[] ).

morph_inflect(Word, Grammemes, Forms) :-
    request(_{action:"inflect", word:Word, grammemes:Grammemes}, Reply),
    ( get_dict(forms, Reply, Forms) -> true ; Forms=[] ).

spell_suggestion(Word, Suggestion) :-
    request(_{action:"spell", word:Word}, Reply),
    get_dict(confident, Reply, true),
    get_dict(suggestion, Reply, Suggestion).
