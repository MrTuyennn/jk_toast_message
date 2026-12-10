import Flutter
import UIKit

/// Cầu nối MethodChannel `jk_toast_message` <-> `PillToastController`.
public class JkToastMessagePlugin: NSObject, FlutterPlugin {
    private let channel: FlutterMethodChannel
    private let controller = PillToastController()

    init(channel: FlutterMethodChannel) {
        self.channel = channel
        super.init()
        controller.emit = { [weak channel] type, id, reason in
            var arguments: [String: Any] = ["type": type, "id": id]
            if let reason = reason { arguments["reason"] = reason }
            channel?.invokeMethod("onEvent", arguments: arguments)
        }
    }

    public static func register(with registrar: FlutterPluginRegistrar) {
        let channel = FlutterMethodChannel(name: "jk_toast_message", binaryMessenger: registrar.messenger())
        let instance = JkToastMessagePlugin(channel: channel)
        registrar.addMethodCallDelegate(instance, channel: channel)
    }

    public func detachFromEngine(for registrar: FlutterPluginRegistrar) {
        controller.teardown()
    }

    public func handle(_ call: FlutterMethodCall, result: @escaping FlutterResult) {
        switch call.method {
        case "show":
            guard let args = call.arguments as? [String: Any],
                  let id = (args["id"] as? NSNumber)?.intValue,
                  let message = args["message"] as? String else {
                result(FlutterError(code: "bad_args", message: "Thiếu id hoặc message", details: nil))
                return
            }
            controller.show(makeContent(id: id, message: message, args: args))
            result(nil)

        case "dismiss":
            controller.dismiss()
            result(nil)

        default:
            result(FlutterMethodNotImplemented)
        }
    }

    private func makeContent(id: Int, message: String, args: [String: Any]) -> PillToastContent {
        let style = GlassStyle.default

        // avatarBytes được ưu tiên hơn avatarUrl.
        var avatar: UIImage?
        if let typed = args["avatarBytes"] as? FlutterStandardTypedData {
            avatar = PillToastController.downsample(data: typed.data, pointSize: style.avatarSize)
        }
        var avatarURL: URL?
        if avatar == nil,
           let raw = args["avatarUrl"] as? String,
           let url = URL(string: raw),
           let scheme = url.scheme?.lowercased(),
           scheme == "http" || scheme == "https" {
            avatarURL = url
        }

        var icon: UIImage?
        if let typed = args["iconBytes"] as? FlutterStandardTypedData {
            icon = UIImage(data: typed.data)?.withRenderingMode(.alwaysTemplate)
        }
        let iconColor = (args["iconColor"] as? NSNumber).map { PillToastContent.color(argb: $0.int64Value) }

        let durationMs = (args["durationMs"] as? NSNumber)?.doubleValue ?? 2500
        let subtitle = args["subtitle"] as? String

        return PillToastContent(
            id: id,
            message: message,
            subtitle: (subtitle?.isEmpty ?? true) ? nil : subtitle,
            avatar: avatar,
            avatarURL: avatarURL,
            icon: icon,
            iconColor: iconColor,
            position: PillToastPositionOption(rawValue: (args["position"] as? String) ?? "top") ?? .top,
            duration: durationMs / 1000,
            haptic: (args["haptic"] as? Bool) ?? true,
            dismissOnTap: (args["dismissOnTap"] as? Bool) ?? true,
            theme: PillToastThemeOption(rawValue: (args["theme"] as? String) ?? "system") ?? .system,
            dismissLabel: (args["dismissLabel"] as? String) ?? "Dismiss"
        )
    }
}
