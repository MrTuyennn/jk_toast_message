package dev.juncook.jk_toast_message

import android.os.Handler
import android.os.Looper
import io.flutter.embedding.engine.plugins.FlutterPlugin
import io.flutter.embedding.engine.plugins.activity.ActivityAware
import io.flutter.embedding.engine.plugins.activity.ActivityPluginBinding
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import io.flutter.plugin.common.MethodChannel.MethodCallHandler
import io.flutter.plugin.common.MethodChannel.Result

/** Cầu nối MethodChannel `jk_toast_message` <-> [PillToastController]. */
class JkToastMessagePlugin : FlutterPlugin, MethodCallHandler, ActivityAware {

    private var channel: MethodChannel? = null
    private var controller: PillToastController? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onAttachedToEngine(binding: FlutterPlugin.FlutterPluginBinding) {
        val methodChannel = MethodChannel(binding.binaryMessenger, CHANNEL_NAME)
        methodChannel.setMethodCallHandler(this)
        channel = methodChannel
        controller = PillToastController { type, id, reason ->
            val args = HashMap<String, Any?>()
            args["type"] = type
            args["id"] = id
            if (reason != null) args["reason"] = reason
            channel?.invokeMethod("onEvent", args)
        }
    }

    override fun onDetachedFromEngine(binding: FlutterPlugin.FlutterPluginBinding) {
        channel?.setMethodCallHandler(null)
        controller?.destroy()
        controller = null
        channel = null
    }

    override fun onMethodCall(call: MethodCall, result: Result) {
        val controller = controller
        if (controller == null) {
            result.error("unavailable", "Plugin chưa được gắn vào engine", null)
            return
        }
        when (call.method) {
            "show" -> {
                val id = call.argument<Number>("id")?.toInt()
                val message = call.argument<String>("message")
                if (id == null || message == null) {
                    result.error("bad_args", "Thiếu id hoặc message", null)
                    return
                }
                val content = PillContent(
                    id = id,
                    message = message,
                    subtitle = call.argument<String>("subtitle"),
                    avatarBytes = call.argument<ByteArray>("avatarBytes"),
                    avatarUrl = call.argument<String>("avatarUrl"),
                    iconBytes = call.argument<ByteArray>("iconBytes"),
                    iconColor = call.argument<Number>("iconColor")?.toLong()?.toInt(),
                    centered = call.argument<String>("position") == "center",
                    durationMs = call.argument<Number>("durationMs")?.toLong() ?: 2500L,
                    haptic = call.argument<Boolean>("haptic") ?: true,
                    dismissOnTap = call.argument<Boolean>("dismissOnTap") ?: true,
                    liveBackdrop = call.argument<Boolean>("liveBackdrop") ?: true,
                    theme = call.argument<String>("theme") ?: "system",
                    dismissLabel = call.argument<String>("dismissLabel") ?: "Dismiss",
                )
                controller.show(content)
                result.success(null)
            }

            "dismiss" -> {
                controller.dismiss()
                result.success(null)
            }

            else -> result.notImplemented()
        }
    }

    // ---- ActivityAware ----

    override fun onAttachedToActivity(binding: ActivityPluginBinding) {
        controller?.attach(binding.activity)
    }

    override fun onDetachedFromActivityForConfigChanges() {
        controller?.detach()
    }

    override fun onReattachedToActivityForConfigChanges(binding: ActivityPluginBinding) {
        controller?.attach(binding.activity)
    }

    override fun onDetachedFromActivity() {
        controller?.detach()
    }

    private companion object {
        const val CHANNEL_NAME = "jk_toast_message"
    }
}
