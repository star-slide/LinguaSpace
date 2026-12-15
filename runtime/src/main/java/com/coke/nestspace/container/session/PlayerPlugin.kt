package com.coke.nestspace.container.session

import com.coke.nestspace.container.identity.HostIdentity
import java.io.File
import java.util.zip.ZipFile

/** Prepare the signed, dependency-free Unity plugin before guest code starts. */
internal object PlayerPlugin {
    fun mount(activity: String): List<String> {
        if (!activity.contains("UnityPlayer")) return emptyList()
        return runCatching {
            val dir = requireNotNull(HostIdentity.application).codeCacheDir
            val bytes = ZipFile(HostIdentity.baseApkPath).use { apk ->
                apk.getInputStream(apk.getEntry("assets/lingua-player.jar")).use { it.readBytes() }
            }
            val dest = File(dir, "lingua-player.jar")
            if (!dest.isFile || dest.canWrite() || dest.length() != bytes.size.toLong() ||
                !dest.readBytes().contentEquals(bytes)) {
                val temp = File.createTempFile("player-", ".jar", dir)
                try {
                    temp.outputStream().use {
                        check(temp.setReadOnly())
                        it.write(bytes)
                    }
                    check(temp.renameTo(dest))
                } finally { temp.delete() }
            }
            listOf(dest.absolutePath)
        }.getOrDefault(emptyList())
    }
}
