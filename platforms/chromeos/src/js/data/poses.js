// Solar Web 6.8.0 — central asset registry (Solar character poses + app icons).
// Every image path in the app goes through here so the build can inline (data-URI) every
// pose/icon into the portable single-file Solar-Web-6.8.0.html and verify none is missed.
// Icons: all 10 Android 3.4.7 header brand-mark state icons (verbatim from Solar Android 3.4.7):
//   app_icon.svg                IDLE (animated eyes & smile face)
//   app_icon_anonymous.svg      ANONYMOUS (spy Fedora + Wayfarer sunglasses)
//   app_icon_listening.svg      LISTENING (cupped hands + sound waves)
//   app_icon_device.svg         DEVICE (held phone + floating device icons)
//   app_icon_painter.svg        CREATING_IMAGE (beret painter + brush + palette)
//   app_icon_reading_page.svg   READING_PAGES (open paper + scanning eyes)
//   app_icon_thinking.svg       SEARCHING (detective magnifying glass)
//   app_icon_files.svg          REVIEWING_FILES (smokey glasses + floating files)
//   app_icon_writing.svg        WRITING (laptop + typing hands)
//   app_icon_think_pose.svg     THINKING (hands under chin + thought bubble)
window.Solar = window.Solar || {}; Solar.DATA = Solar.DATA || {};

Solar.DATA.ASSETS = {
  poses: {
    acorn: 'assets/poses/solar_pose_acorn.png',
    back: 'assets/poses/solar_pose_back.png',
    jump: 'assets/poses/solar_pose_jump.png',
    sleep: 'assets/poses/solar_pose_sleep.png',
    think: 'assets/poses/solar_pose_think.png',
    walk: 'assets/poses/solar_pose_walk.png',
    wave: 'assets/poses/solar_pose_wave.png'
  },
  icons: {
    app: 'assets/icons/icon-192.png',
    face: 'assets/icons/app_icon.svg',
    emblem: 'assets/icons/app_icon.svg',
    anon: 'assets/icons/app_icon_anonymous.svg',
    listening: 'assets/icons/app_icon_listening.svg',
    device: 'assets/icons/app_icon_device.svg',
    painter: 'assets/icons/app_icon_painter.svg',
    reading: 'assets/icons/app_icon_reading_page.svg',
    searching: 'assets/icons/app_icon_thinking.svg',
    files: 'assets/icons/app_icon_files.svg',
    writing: 'assets/icons/app_icon_writing.svg',
    thinking: 'assets/icons/app_icon_think_pose.svg',
    favicon: 'assets/icons/favicon-32.png',
    touch: 'assets/icons/apple-touch-icon.png'
  }
};

// Resolve a Solar pose (e.g. 'acorn') to its URL — an inlined data URI in the single-file build.
Solar.pose = function (name) {
  var poses = Solar.DATA.ASSETS.poses;
  return poses[name] || poses.acorn;
};

// Resolve an app icon (e.g. 'app', 'anon') to its URL.
Solar.asset = function (name) {
  var icons = Solar.DATA.ASSETS.icons;
  return icons[name] || icons.app;
};
