package com.musefid.app

/** Jembatan ke kode Rust di folder core/. */
object Core {
    init { System.loadLibrary("musefid_core") }

    external fun parseProxy(line: String): String
    external fun startBridge(line: String, token: String): Int
    external fun lastError(): String
}
