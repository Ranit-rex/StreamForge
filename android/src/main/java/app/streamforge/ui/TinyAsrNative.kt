package app.streamforge.ui

/** JNI interface to upstream Apache-2.0 TinyASR C API. */
internal object TinyAsrNative {
    val available: Boolean = runCatching { System.loadLibrary("castdoo_tinyasr"); true }.getOrDefault(false)
    external fun open(modelPath: String, vadPath: String, language: String): String
    external fun push(samples: ShortArray, count: Int): String
    external fun finish(): String
    external fun close()
}
