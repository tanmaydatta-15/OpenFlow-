#include <jni.h>
#include <android/log.h>

#include <algorithm>
#include <cctype>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <mutex>
#include <string>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>
#include <vector>

#define LOG_TAG "OpenWhisprTinyASR"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

constexpr int kSampleRateHz = 16000;
constexpr int kMaxChunkSeconds = 30;
constexpr size_t kMaxSamples = static_cast<size_t>(kSampleRateHz) * static_cast<size_t>(kMaxChunkSeconds);
constexpr size_t kErrBufSize = 512;

struct TinyAsrModelsOpaque;
struct TinyAsrSessionOpaque;

using FnTinyAsrVersion = int (*)();
using FnTinyAsrLoad = TinyAsrModelsOpaque* (*)(
        const void* asr_data, size_t asr_len,
        const void* vad_data, size_t vad_len,
        char* err, size_t err_len);
using FnTinyAsrLoadFile = TinyAsrModelsOpaque* (*)(
        const char* asr_path, const char* vad_path,
        char* err, size_t err_len);
using FnTinyAsrSetThreads = void (*)(TinyAsrModelsOpaque* m, int n);
using FnTinyAsrFree = void (*)(TinyAsrModelsOpaque* m);

using FnTinyAsrSessionNew = TinyAsrSessionOpaque* (*)(
        TinyAsrModelsOpaque* m, const char* lang,
        uint64_t clock_ms, int beam, int low_cpu,
        char* err, size_t err_len);
using FnTinyAsrSessionSetContext = void (*)(
        TinyAsrSessionOpaque* s,
        const char* title,
        const char* description,
        const char* caption,
        float score);
using FnTinyAsrSessionPush = const char* (*)(TinyAsrSessionOpaque* s, const float* pcm, size_t n);
using FnTinyAsrSessionFinish = const char* (*)(TinyAsrSessionOpaque* s);
using FnTinyAsrSessionFree = void (*)(TinyAsrSessionOpaque* s);

struct TinyAsrSymbols {
    void* dlHandle = nullptr;
    FnTinyAsrVersion version = nullptr;
    FnTinyAsrLoad load = nullptr;
    FnTinyAsrLoadFile loadFile = nullptr;
    FnTinyAsrSetThreads setThreads = nullptr;
    FnTinyAsrFree freeModels = nullptr;
    FnTinyAsrSessionNew sessionNew = nullptr;
    FnTinyAsrSessionSetContext sessionSetContext = nullptr;
    FnTinyAsrSessionPush sessionPush = nullptr;
    FnTinyAsrSessionFinish sessionFinish = nullptr;
    FnTinyAsrSessionFree sessionFree = nullptr;

    bool hasInferenceApi() const {
        const bool canLoad = (load != nullptr) || (loadFile != nullptr);
        const bool canRun = (sessionNew != nullptr) &&
                            (sessionPush != nullptr) &&
                            (sessionFinish != nullptr) &&
                            (sessionFree != nullptr);
        return canLoad && canRun && (freeModels != nullptr);
    }
};

TinyAsrSymbols resolveTinyAsrSymbols() {
    TinyAsrSymbols syms;
    void* lib = dlopen("libtinyasr.so", RTLD_NOW | RTLD_GLOBAL);
    if (lib == nullptr) {
        lib = RTLD_DEFAULT;
    } else {
        syms.dlHandle = lib;
    }

    syms.version = reinterpret_cast<FnTinyAsrVersion>(dlsym(lib, "tinyasr_version"));
    syms.load = reinterpret_cast<FnTinyAsrLoad>(dlsym(lib, "tinyasr_load"));
    syms.loadFile = reinterpret_cast<FnTinyAsrLoadFile>(dlsym(lib, "tinyasr_load_file"));
    syms.setThreads = reinterpret_cast<FnTinyAsrSetThreads>(dlsym(lib, "tinyasr_set_threads"));
    syms.freeModels = reinterpret_cast<FnTinyAsrFree>(dlsym(lib, "tinyasr_free"));
    syms.sessionNew = reinterpret_cast<FnTinyAsrSessionNew>(dlsym(lib, "tinyasr_session_new"));
    syms.sessionSetContext = reinterpret_cast<FnTinyAsrSessionSetContext>(dlsym(lib, "tinyasr_session_set_context"));
    syms.sessionPush = reinterpret_cast<FnTinyAsrSessionPush>(dlsym(lib, "tinyasr_session_push"));
    syms.sessionFinish = reinterpret_cast<FnTinyAsrSessionFinish>(dlsym(lib, "tinyasr_session_finish"));
    syms.sessionFree = reinterpret_cast<FnTinyAsrSessionFree>(dlsym(lib, "tinyasr_session_free"));
    return syms;
}

struct MappedFile {
    int fd = -1;
    void* ptr = nullptr;
    size_t size = 0;

    bool openAndMap(const std::string& path) {
        closeAndUnmap();
        if (path.empty()) return false;

        fd = open(path.c_str(), O_RDONLY);
        if (fd < 0) {
            LOGE("open('%s') failed (errno=%d: %s)", path.c_str(), errno, strerror(errno));
            return false;
        }
        struct stat st {};
        if (fstat(fd, &st) != 0 || st.st_size <= 0) {
            LOGE("fstat('%s') failed or file empty", path.c_str());
            closeAndUnmap();
            return false;
        }
        size = static_cast<size_t>(st.st_size);
        ptr = mmap(nullptr, size, PROT_READ, MAP_PRIVATE, fd, 0);
        if (ptr == MAP_FAILED) {
            LOGE("mmap(%zu bytes) failed for '%s' (errno=%d: %s)",
                 size, path.c_str(), errno, strerror(errno));
            ptr = nullptr;
            size = 0;
            closeAndUnmap();
            return false;
        }
        madvise(ptr, size, MADV_SEQUENTIAL);
        return true;
    }

    void closeAndUnmap() {
        if (ptr != nullptr) {
            munmap(ptr, size);
            ptr = nullptr;
            size = 0;
        }
        if (fd >= 0) {
            close(fd);
            fd = -1;
        }
    }

    ~MappedFile() {
        closeAndUnmap();
    }
};

struct TinyAsrEngineHandle {
    std::mutex mutex;
    TinyAsrSymbols symbols;
    MappedFile asrModel;
    MappedFile vadModel;
    TinyAsrModelsOpaque* nativeModels = nullptr;
    std::string asrPath;
    std::string vadPath;

    void releaseInternal() {
        if (nativeModels != nullptr && symbols.freeModels != nullptr) {
            symbols.freeModels(nativeModels);
            nativeModels = nullptr;
        }
        asrModel.closeAndUnmap();
        vadModel.closeAndUnmap();
        if (symbols.dlHandle != nullptr) {
            dlclose(symbols.dlHandle);
            symbols.dlHandle = nullptr;
        }
    }

    ~TinyAsrEngineHandle() {
        releaseInternal();
    }
};

std::string trimWhitespace(const std::string& input) {
    const char* ws = " \t\n\r";
    const size_t start = input.find_first_not_of(ws);
    if (start == std::string::npos) return "";
    const size_t end = input.find_last_not_of(ws);
    return input.substr(start, end - start + 1);
}

std::string sanitizeLanguage(const std::string& raw) {
    if (raw.empty()) return "en";
    std::string out;
    out.reserve(raw.size());
    for (unsigned char c : raw) {
        if (std::isalnum(c) || c == '-' || c == '_') {
            out.push_back(static_cast<char>(std::tolower(c)));
        }
    }
    return out.empty() ? "en" : out;
}

std::string toStdString(JNIEnv* env, jstring value) {
    if (value == nullptr) return "";
    const char* chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr) return "";
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

} // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_tanmaydatta_openwhispr_engine_TinyAsrEngine_isNativeEngineLinked(
        JNIEnv* /*env*/,
        jobject /*thiz*/) {
    TinyAsrSymbols syms = resolveTinyAsrSymbols();
    const bool linked = syms.hasInferenceApi();
    if (syms.dlHandle != nullptr) {
        dlclose(syms.dlHandle);
    }
    return linked ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jlong JNICALL
Java_com_tanmaydatta_openwhispr_engine_TinyAsrEngine_initModel(
        JNIEnv* env,
        jobject /*thiz*/,
        jstring modelPathJ,
        jstring vadPathJ) {
    const std::string asrPath = toStdString(env, modelPathJ);
    const std::string vadPath = toStdString(env, vadPathJ);

    if (asrPath.empty()) {
        LOGE("initModel failed: asr model path is empty");
        return 0L;
    }

    const auto t0 = std::chrono::steady_clock::now();
    auto* handle = new (std::nothrow) TinyAsrEngineHandle();
    if (handle == nullptr) {
        LOGE("initModel failed: out of memory allocating engine handle");
        return 0L;
    }

    handle->asrPath = asrPath;
    handle->vadPath = vadPath;

    if (!handle->asrModel.openAndMap(asrPath)) {
        delete handle;
        return 0L;
    }

    if (!vadPath.empty() && !handle->vadModel.openAndMap(vadPath)) {
        LOGW("VAD model '%s' could not be mapped; continuing without separate VAD buffer",
             vadPath.c_str());
    }

    handle->symbols = resolveTinyAsrSymbols();
    if (handle->symbols.hasInferenceApi()) {
        if (handle->symbols.version != nullptr) {
            LOGI("Resolved TinyASR C API version %d", handle->symbols.version());
        }

        char errBuf[kErrBufSize];
        std::memset(errBuf, 0, sizeof(errBuf));

        if (handle->symbols.load != nullptr) {
            handle->nativeModels = handle->symbols.load(
                    handle->asrModel.ptr,
                    handle->asrModel.size,
                    handle->vadModel.ptr,
                    handle->vadModel.size,
                    errBuf,
                    sizeof(errBuf));
        } else if (handle->symbols.loadFile != nullptr) {
            handle->nativeModels = handle->symbols.loadFile(
                    asrPath.c_str(),
                    vadPath.empty() ? nullptr : vadPath.c_str(),
                    errBuf,
                    sizeof(errBuf));
        }

        if (handle->nativeModels == nullptr) {
            LOGE("TinyASR model load failed: %s", errBuf[0] ? errBuf : "unknown error");
        } else {
            if (handle->symbols.setThreads != nullptr) {
                handle->symbols.setThreads(handle->nativeModels, 4);
            }
            LOGI("TinyASR model initialized (%zu bytes ASR, %zu bytes VAD)",
                 handle->asrModel.size, handle->vadModel.size);
        }
    } else {
        LOGW("Model mapped (%zu bytes), waiting for libtinyasr.so built from "
             "TelegramMessenger/TinyASR (--features c-api) via GitHub Actions CI.",
             handle->asrModel.size);
    }

    const auto elapsedMs = std::chrono::duration_cast<std::chrono::milliseconds>(
            std::chrono::steady_clock::now() - t0).count();
    LOGI("initModel completed in %lld ms (nativeModels=%p)",
         static_cast<long long>(elapsedMs),
         static_cast<void*>(handle->nativeModels));

    return reinterpret_cast<jlong>(handle);
}

JNIEXPORT jstring JNICALL
Java_com_tanmaydatta_openwhispr_engine_TinyAsrEngine_transcribePcm(
        JNIEnv* env,
        jobject /*thiz*/,
        jlong handlePtr,
        jfloatArray pcmData,
        jstring languageJ,
        jstring contextHintJ) {
    if (handlePtr == 0L || pcmData == nullptr) {
        LOGE("transcribePcm called with invalid handle or null PCM buffer");
        return env->NewStringUTF("");
    }

    auto* handle = reinterpret_cast<TinyAsrEngineHandle*>(handlePtr);
    std::lock_guard<std::mutex> lock(handle->mutex);

    if (handle->nativeModels == nullptr || !handle->symbols.hasInferenceApi()) {
        LOGE("transcribePcm skipped: TinyASR native library not linked in this build");
        return env->NewStringUTF("");
    }

    const jsize rawLen = env->GetArrayLength(pcmData);
    if (rawLen <= 0) {
        return env->NewStringUTF("");
    }

    const std::string language = sanitizeLanguage(toStdString(env, languageJ));
    const std::string contextHint = toStdString(env, contextHintJ);
    const size_t sampleCount = std::min(static_cast<size_t>(rawLen), kMaxSamples);

    jfloat* rawSamples = env->GetFloatArrayElements(pcmData, nullptr);
    if (rawSamples == nullptr) {
        LOGE("GetFloatArrayElements returned null");
        return env->NewStringUTF("");
    }

    std::vector<float> sanitized(sampleCount);
    double sumSquares = 0.0;
    for (size_t i = 0; i < sampleCount; ++i) {
        float v = rawSamples[i];
        if (!std::isfinite(v)) {
            v = 0.0f;
        } else if (v > 1.0f) {
            v = 1.0f;
        } else if (v < -1.0f) {
            v = -1.0f;
        }
        sanitized[i] = v;
        sumSquares += static_cast<double>(v) * static_cast<double>(v);
    }
    env->ReleaseFloatArrayElements(pcmData, rawSamples, JNI_ABORT);

    const double rms = std::sqrt(sumSquares / static_cast<double>(sampleCount));
    if (rms < 1e-4) {
        return env->NewStringUTF("");
    }

    const auto t0 = std::chrono::steady_clock::now();
    char errBuf[kErrBufSize];
    std::memset(errBuf, 0, sizeof(errBuf));

    const uint64_t clockMs = static_cast<uint64_t>(
            std::chrono::duration_cast<std::chrono::milliseconds>(
                    std::chrono::steady_clock::now().time_since_epoch()).count());

    TinyAsrSessionOpaque* session = handle->symbols.sessionNew(
            handle->nativeModels,
            language.c_str(),
            clockMs,
            1,
            0,
            errBuf,
            sizeof(errBuf));

    if (session == nullptr) {
        LOGE("tinyasr_session_new failed for lang='%s': %s",
             language.c_str(), errBuf[0] ? errBuf : "unknown error");
        return env->NewStringUTF("");
    }

    if (!contextHint.empty() && handle->symbols.sessionSetContext != nullptr) {
        handle->symbols.sessionSetContext(session, nullptr, contextHint.c_str(), nullptr, 1.0f);
    }

    std::string combined;
    constexpr size_t kPushChunk = 1600;
    for (size_t offset = 0; offset < sampleCount; offset += kPushChunk) {
        const size_t n = std::min(kPushChunk, sampleCount - offset);
        const char* partial = handle->symbols.sessionPush(session, sanitized.data() + offset, n);
        if (partial != nullptr && partial[0] != '\0') {
            if (!combined.empty() && combined.back() != ' ') combined.push_back(' ');
            combined.append(partial);
        }
    }

    const char* finalText = handle->symbols.sessionFinish(session);
    if (finalText != nullptr && finalText[0] != '\0') {
        if (!combined.empty() && combined.back() != ' ') combined.push_back(' ');
        combined.append(finalText);
    }

    handle->symbols.sessionFree(session);

    const std::string result = trimWhitespace(combined);
    const auto inferMs = std::chrono::duration_cast<std::chrono::milliseconds>(
            std::chrono::steady_clock::now() - t0).count();
    LOGI("TinyASR transcribed %.2fs audio in %lld ms (lang=%s, chars=%zu)",
         static_cast<double>(sampleCount) / static_cast<double>(kSampleRateHz),
         static_cast<long long>(inferMs),
         language.c_str(),
         result.size());

    return env->NewStringUTF(result.c_str());
}

JNIEXPORT void JNICALL
Java_com_tanmaydatta_openwhispr_engine_TinyAsrEngine_releaseModel(
        JNIEnv* /*env*/,
        jobject /*thiz*/,
        jlong handlePtr) {
    if (handlePtr == 0L) return;
    auto* handle = reinterpret_cast<TinyAsrEngineHandle*>(handlePtr);
    {
        std::lock_guard<std::mutex> lock(handle->mutex);
        handle->releaseInternal();
    }
    delete handle;
    LOGI("Released TinyAsrEngineHandle");
}

} // extern "C"
