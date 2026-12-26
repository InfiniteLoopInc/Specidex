package com.infiniteloopinc.specidex

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.util.Log
import java.nio.channels.FileChannel

/** Opens the models straight from the installed app, so the phone doesn't hold a second copy of them. */
object ModelFile {
    fun open(context: Context, env: OrtEnvironment, asset: String, options: OrtSession.SessionOptions): OrtSession {
        val start = System.currentTimeMillis()
        // Works because build.gradle.kts keeps .onnx files uncompressed inside the APK.
        val model = context.assets.openFd(asset).use { fd ->
            fd.createInputStream().use { it.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.length) }
        }
        val session = env.createSession(model, options)
        Log.i("Specidex", "Opened $asset in ${System.currentTimeMillis() - start} ms")
        return session
    }

    /** Versions up to build 47 copied the models here (about 700 MB). */
    fun deleteOldCopies(context: Context) {
        context.noBackupFilesDir.listFiles()
            ?.filter { it.name.endsWith(".onnx") || it.name.endsWith(".onnx.tmp") }
            ?.forEach { if (it.delete()) Log.i("Specidex", "Deleted the old copy ${it.name}") }
    }
}
