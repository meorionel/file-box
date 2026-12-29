package moe.meorion.filebox

import java.io.File
import java.util.Locale
import java.util.UUID

private val deviceUuid = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}", RegexOption.IGNORE_CASE)
private val serviceUuid = Regex("(${deviceUuid.pattern})(?: \\(\\d+\\))?$", RegexOption.IGNORE_CASE)

internal fun peerIdentity(serviceName: String, advertisedId: String? = null): String {
    val id = advertisedId?.takeIf { deviceUuid.matches(it) }
        ?: serviceUuid.find(serviceName)?.groupValues?.get(1)
    return id?.let { "device:${it.lowercase(Locale.ROOT)}" } ?: "service:$serviceName"
}

internal fun persistentDeviceId(directory: File): String {
    val file = File(directory, "device-id")
    if (file.isFile) return file.readText().trim().also { check(deviceUuid.matches(it)) { "设备标识无效" } }
    return UUID.randomUUID().toString().also { writeAtomicText(file, it) }
}
