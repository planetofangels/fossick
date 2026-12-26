#include <jni.h>
#include <malloc.h>

#include <cstdio>
#include <future>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

#include "compact_lang_det.h"
#include "translator/parser.h"
#include "translator/response.h"
#include "translator/service.h"

extern "C" {
typedef struct { const void* src; size_t size; size_t pos; } ZSTD_inBuffer;
typedef struct { void* dst; size_t size; size_t pos; } ZSTD_outBuffer;
typedef struct ZSTD_DCtx_s ZSTD_DStream;
ZSTD_DStream* ZSTD_createDStream(void);
size_t ZSTD_freeDStream(ZSTD_DStream*);
size_t ZSTD_decompressStream(ZSTD_DStream*, ZSTD_outBuffer*, ZSTD_inBuffer*);
unsigned ZSTD_isError(size_t);
}

using namespace marian::bergamot;
using Model = std::shared_ptr<TranslationModel>;

namespace {
std::mutex lock;
std::unique_ptr<AsyncService> service;

std::string text(JNIEnv* env, jbyteArray a) {
  std::string s(env->GetArrayLength(a), '\0');
  env->GetByteArrayRegion(a, 0, s.size(), reinterpret_cast<jbyte*>(&s[0]));
  return s;
}

jbyteArray bytes(JNIEnv* env, const std::string& s) {
  jbyteArray a = env->NewByteArray(s.size());
  env->SetByteArrayRegion(a, 0, s.size(), reinterpret_cast<const jbyte*>(s.data()));
  return a;
}

void fail(JNIEnv* env, const char* why) { env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), why); }
}  // namespace

extern "C" JNIEXPORT void JNICALL Java_lolz_planetofangels_fossick_Engine_start(JNIEnv*, jobject, jint workers) {
  std::lock_guard<std::mutex> guard(lock);
  if (service) return;
  marian::setThrowExceptionOnAbort(true);
  AsyncService::Config config;
  config.numWorkers = workers;
  service = std::make_unique<AsyncService>(config);
}

// The workers keep the last model alive, so stopping them is what gives the memory back
extern "C" JNIEXPORT void JNICALL Java_lolz_planetofangels_fossick_Engine_stop(JNIEnv*, jobject) {
  std::lock_guard<std::mutex> guard(lock);
  service.reset();
  mallopt(M_PURGE, 0);
}

// Same settings as Firefox, with less memory set aside
extern "C" JNIEXPORT jlong JNICALL Java_lolz_planetofangels_fossick_Engine_load(
    JNIEnv* env, jobject, jbyteArray model, jbyteArray lex, jbyteArray source, jbyteArray target) {
  try {
    std::string config = "models: [\"" + text(env, model) + "\"]\nshortlist: [\"" + text(env, lex) + "\", false]\nvocabs: [\"" +
                         text(env, source) + "\", \"" + text(env, target) + "\"]\n" +
                         "beam-size: 1\nnormalize: 1.0\nword-penalty: 0\nmax-length-break: 128\nmini-batch-words: 1024\n"
                         "workspace: 64\nmax-length-factor: 2.0\nskip-cost: true\ncpu-threads: 0\nquiet: true\n"
                         "quiet-translation: true\ngemm-precision: int8shiftAlphaAll\nalignment: soft\n";
    return reinterpret_cast<jlong>(new Model(service->createCompatibleModel(parseOptionsFromString(config, false))));
  } catch (const std::exception& e) {
    fail(env, e.what());
    return 0;
  }
}

extern "C" JNIEXPORT void JNICALL Java_lolz_planetofangels_fossick_Engine_free(JNIEnv*, jobject, jlong model) {
  delete reinterpret_cast<Model*>(model);
}

// With a second model the text goes through English first
extern "C" JNIEXPORT jobjectArray JNICALL Java_lolz_planetofangels_fossick_Engine_translate(
    JNIEnv* env, jobject, jlong first, jlong second, jobjectArray texts) {
  try {
    const jsize count = env->GetArrayLength(texts);
    std::vector<std::promise<std::string>> results(count);
    for (jsize i = 0; i < count; i++) {
      auto item = static_cast<jbyteArray>(env->GetObjectArrayElement(texts, i));
      std::string source = text(env, item);
      env->DeleteLocalRef(item);
      auto done = [&results, i](Response&& r) { results[i].set_value(std::move(r.target.text)); };
      if (second) service->pivot(*reinterpret_cast<Model*>(first), *reinterpret_cast<Model*>(second), std::move(source), done);
      else service->translate(*reinterpret_cast<Model*>(first), std::move(source), done);
    }
    jobjectArray out = env->NewObjectArray(count, env->FindClass("[B"), nullptr);
    for (jsize i = 0; i < count; i++) {
      jbyteArray b = bytes(env, results[i].get_future().get());
      env->SetObjectArrayElement(out, i, b);
      env->DeleteLocalRef(b);
    }
    return out;
  } catch (const std::exception& e) {
    fail(env, e.what());
    return nullptr;
  }
}

// The language code, or null when the text doesn't clearly belong to one
extern "C" JNIEXPORT jstring JNICALL Java_lolz_planetofangels_fossick_Engine_detect(JNIEnv* env, jobject, jbyteArray input) {
  const std::string s = text(env, input);
  bool reliable = false;
  const auto language = CLD2::DetectLanguage(s.data(), s.size(), true, &reliable);
  return reliable && language != CLD2::UNKNOWN_LANGUAGE ? env->NewStringUTF(CLD2::LanguageCode(language)) : nullptr;
}

extern "C" JNIEXPORT jboolean JNICALL Java_lolz_planetofangels_fossick_Engine_unpack(JNIEnv* env, jobject, jbyteArray from, jbyteArray to) {
  FILE* in = fopen(text(env, from).c_str(), "rb");
  FILE* out = fopen(text(env, to).c_str(), "wb");
  ZSTD_DStream* stream = ZSTD_createDStream();
  std::vector<char> a(1 << 17), b(1 << 17);
  bool good = in && out && stream;
  size_t left = 1;
  while (good) {
    ZSTD_inBuffer i{a.data(), fread(a.data(), 1, a.size(), in), 0};
    if (i.size == 0) break;
    while (good && i.pos < i.size) {
      ZSTD_outBuffer o{b.data(), b.size(), 0};
      left = ZSTD_decompressStream(stream, &o, &i);
      good = !ZSTD_isError(left) && fwrite(b.data(), 1, o.pos, out) == o.pos;
    }
  }
  if (stream) ZSTD_freeDStream(stream);
  if (in) fclose(in);
  if (out) good = fclose(out) == 0 && good;
  return good && left == 0;
}
