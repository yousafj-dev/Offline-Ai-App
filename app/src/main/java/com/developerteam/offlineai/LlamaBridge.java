package com.developerteam.offlineai;
public class LlamaBridge {
    static { System.loadLibrary("offlineai"); }
    public interface TokenCallback { void onToken(String piece); }
    public native boolean nativeLoad(String modelPath, int threads);
    public native String nativeGenerate(String prompt, int maxTokens, TokenCallback cb);
}
