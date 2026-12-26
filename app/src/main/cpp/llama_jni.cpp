#include <jni.h>
#include <string>
#include <vector>
#include "llama.h"

static llama_model * g_model = nullptr;
static llama_context * g_ctx = nullptr;
static const llama_vocab * g_vocab = nullptr;

// Return length of longest valid UTF-8 prefix (token pieces can split a character).
static size_t utf8_valid_prefix(const std::string & s) {
    size_t i = 0, last = 0;
    while (i < s.size()) {
        unsigned char c = (unsigned char)s[i];
        size_t len = c < 0x80 ? 1 : (c >> 5) == 0x6 ? 2 : (c >> 4) == 0xE ? 3 : (c >> 3) == 0x1E ? 4 : 1;
        if (i + len > s.size()) break;
        i += len;
        last = i;
    }
    return last;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_developerteam_offlineai_LlamaBridge_nativeLoad(JNIEnv * env, jobject, jstring path, jint threads) {
    const char * p = env->GetStringUTFChars(path, nullptr);
    llama_backend_init();
    llama_model_params mp = llama_model_default_params();
    g_model = llama_model_load_from_file(p, mp);
    env->ReleaseStringUTFChars(path, p);
    if (!g_model) return JNI_FALSE;
    g_vocab = llama_model_get_vocab(g_model);
    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = 1024;              // was 2048: less KV memory, faster on 4 GB phones
    cp.n_batch = 512;             // prompt processed in one pass
    cp.n_ubatch = 512;
    int t = threads < 2 ? 2 : (threads > 6 ? 6 : threads);
    cp.n_threads = t;
    cp.n_threads_batch = t;
    cp.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_ENABLED;
    cp.type_k = GGML_TYPE_Q8_0;   // KV cache quantization: less memory traffic
    cp.type_v = GGML_TYPE_Q8_0;
    g_ctx = llama_init_from_model(g_model, cp);
    return g_ctx ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_developerteam_offlineai_LlamaBridge_nativeGenerate(JNIEnv * env, jobject, jstring prompt, jint maxTokens, jobject cb) {
    if (!g_ctx || !g_vocab) return env->NewStringUTF("");
    jmethodID onToken = nullptr;
    if (cb) {
        jclass cls = env->GetObjectClass(cb);
        onToken = env->GetMethodID(cls, "onToken", "(Ljava/lang/String;)V");
        env->DeleteLocalRef(cls);
    }
    const char * p = env->GetStringUTFChars(prompt, nullptr);
    std::string text(p);
    env->ReleaseStringUTFChars(prompt, p);
    std::vector<llama_token> tokens(text.size() + 16);
    int n = llama_tokenize(g_vocab, text.c_str(), (int)text.size(), tokens.data(), (int)tokens.size(), false, true);
    if (n < 0) { tokens.resize(-n); n = llama_tokenize(g_vocab, text.c_str(), (int)text.size(), tokens.data(), (int)tokens.size(), false, true); }
    if (n <= 0) return env->NewStringUTF("");
    tokens.resize(n);
    llama_memory_clear(llama_get_memory(g_ctx), true);
    llama_batch batch = llama_batch_get_one(tokens.data(), n);
    if (llama_decode(g_ctx, batch) != 0) return env->NewStringUTF("");
    auto sparams = llama_sampler_chain_default_params();
    llama_sampler * smpl = llama_sampler_chain_init(sparams);
    llama_sampler_chain_add(smpl, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(smpl, llama_sampler_init_top_p(0.9f, 1));
    llama_sampler_chain_add(smpl, llama_sampler_init_temp(0.7f));
    llama_sampler_chain_add(smpl, llama_sampler_init_dist(42));
    std::string out, pending;
    for (int i = 0; i < maxTokens; i++) {
        llama_token tok = llama_sampler_sample(smpl, g_ctx, -1);
        if (llama_vocab_is_eog(g_vocab, tok)) break;
        char buf[256];
        int len = llama_token_to_piece(g_vocab, tok, buf, sizeof(buf), 0, true);
        if (len > 0) {
            out.append(buf, len);
            pending.append(buf, len);
            size_t valid = utf8_valid_prefix(pending);
            if (onToken && valid > 0) {
                jstring piece = env->NewStringUTF(pending.substr(0, valid).c_str());
                if (piece) { env->CallVoidMethod(cb, onToken, piece); env->DeleteLocalRef(piece); }
                pending.erase(0, valid);
            }
        }
        llama_batch b = llama_batch_get_one(&tok, 1);
        if (llama_decode(g_ctx, b) != 0) break;
    }
    llama_sampler_free(smpl);
    return env->NewStringUTF(out.c_str());
}
