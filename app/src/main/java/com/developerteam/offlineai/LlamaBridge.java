package com.developerteam.offlineai;
public class LlamaBridge {
    static { System.loadLibrary("offlineai"); }
    public native boolean nativeLoad(String modelPath);
    public native String nativeGenerate(String prompt, int maxTokens);
}
