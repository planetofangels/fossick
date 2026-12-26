# Added to Mozilla's inference project by build.sh

# marian sets these for its own files only, but its headers need them too
target_compile_options(bergamot-translator-source PUBLIC -DARM -DFMA -DSSE -DUSE_RUY_SGEMM=1 -flax-vector-conversions
    -fno-strict-aliasing "SHELL:-include fenv.h")

foreach(name cldutil cldutil_shared compact_lang_det compact_lang_det_hint_code compact_lang_det_impl debug fixunicodevalue
        generated_entities generated_language generated_ulscript getonescriptspan lang_script offsetmap scoreonescriptspan
        tote utf8statetable cld_generated_cjk_uni_prop_80 cld2_generated_cjk_compatible cld_generated_cjk_delta_bi_4
        generated_distinct_bi_0 cld2_generated_quadchrome_2 cld2_generated_deltaoctachrome cld2_generated_distinctoctachrome
        cld_generated_score_quad_octa_2)
    list(APPEND CLD2 ${CLD2_DIR}/internal/${name}.cc)
endforeach()

add_library(engine SHARED engine.cpp ${ZSTD_DIR}/zstddeclib.c ${CLD2})
set_source_files_properties(${CLD2} PROPERTIES COMPILE_FLAGS "-w -Wno-narrowing -std=c++14")
set_source_files_properties(${ZSTD_DIR}/zstddeclib.c PROPERTIES COMPILE_FLAGS "-w")
target_include_directories(engine PRIVATE ${CLD2_DIR}/public ${ZSTD_DIR})
target_link_libraries(engine PRIVATE bergamot-translator-source)
target_link_options(engine PRIVATE -Wl,--exclude-libs,ALL -Wl,--gc-sections -Wl,-s
    -Wl,--version-script=${CMAKE_CURRENT_SOURCE_DIR}/exports.txt)
