#
# To learn more about a Podspec see http://guides.cocoapods.org/syntax/podspec.html.
# Run `pod lib lint jk_toast_message.podspec` to validate before publishing.
#
Pod::Spec.new do |s|
  s.name             = 'jk_toast_message'
  s.version          = '1.0.0'
  s.summary          = 'Pill-shaped glass toast drawn natively with SwiftUI.'
  s.description      = <<-DESC
Pill-shaped toast (Instagram style) drawn natively with SwiftUI. Uses real Liquid Glass on iOS 26+
and a hand-built glass recipe (UIVisualEffectView + gradients) on iOS 15-25.
                       DESC
  s.homepage         = 'https://pub.dev/packages/jk_toast_message'
  s.license          = { :type => 'MIT', :file => '../LICENSE' }
  s.author           = 'MrTuyennn'
  s.source           = { :path => '.' }
  s.source_files = 'jk_toast_message/Sources/jk_toast_message/**/*.swift'
  s.dependency 'Flutter'
  s.platform = :ios, '15.0'
  s.frameworks = 'UIKit', 'SwiftUI'

  # Flutter.framework does not contain a i386 slice.
  s.pod_target_xcconfig = { 'DEFINES_MODULE' => 'YES', 'EXCLUDED_ARCHS[sdk=iphonesimulator*]' => 'i386' }
  s.swift_version = '5.0'

  s.resource_bundles = {'jk_toast_message_privacy' => ['jk_toast_message/Sources/jk_toast_message/PrivacyInfo.xcprivacy']}
end
