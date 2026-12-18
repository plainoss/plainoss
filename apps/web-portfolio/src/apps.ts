export interface AppScreenshot {
  src: string;
  caption: string;
  alt: string;
  width: number;
  height: number;
}

export interface PlainOssApp {
  slug: string;
  name: string;
  tagline: string;
  summary: string;
  icon: string;
  stageBg: string;
  stageAccent: string;
  playStoreUrl: string;
  appStoreUrl: string | null;
  webAppUrl: string | null;
  githubUrl: string;
  privacyUrl: string;
  platforms: string[];
  permissions: string;
  highlights: string[];
  screenshots: AppScreenshot[];
}

const REPO = "https://github.com/plainoss/plainoss";

export const APPS: PlainOssApp[] = [
  {
    slug: "ar-ruler",
    name: "AR Ruler",
    tagline: "Estimate distance, paths, area, and angles with your camera.",
    summary:
      "Point your camera at a surface, place points, and save measurements locally with photo overlays. Works on Android and the web, with iOS coming soon.",
    icon: "/media/ar-ruler/icon.webp",
    stageBg: "#111b14",
    stageAccent: "#c8f06a",
    playStoreUrl:
      "https://play.google.com/store/apps/details?id=app.plainoss.arruler",
    appStoreUrl: null,
    webAppUrl: "https://ar-ruler.plainoss.app",
    githubUrl: `${REPO}/tree/main/apps/ar-ruler-mobile`,
    privacyUrl: `${REPO}/blob/main/docs/ar-ruler-privacy.md`,
    platforms: ["Android", "Web", "iOS soon"],
    permissions: "Camera only (ARCore / ARKit)",
    highlights: [
      "Four modes: distance, multi-segment path, closed area, and 3-point angle.",
      "Saves measurements privately on-device with annotated camera photos.",
      "Switch between meters, centimeters, millimeters, inches, feet, and yards.",
      "Shared Kotlin engine for mobile and a standalone TypeScript web app.",
    ],
    screenshots: [
      {
        src: "/media/ar-ruler/1.webp",
        caption: "Live camera distance",
        alt: "AR Ruler measuring 1.42 m in distance mode",
        width: 600,
        height: 1304,
      },
      {
        src: "/media/ar-ruler/2.webp",
        caption: "Distance, path, area, angle",
        alt: "AR Ruler mode selector showing distance, path, area, and angle tools",
        width: 600,
        height: 1304,
      },
      {
        src: "/media/ar-ruler/3.webp",
        caption: "On-device history",
        alt: "AR Ruler saved measurement history",
        width: 600,
        height: 1304,
      },
      {
        src: "/media/ar-ruler/4.webp",
        caption: "Closed area measurement",
        alt: "AR Ruler measuring a 12 m² closed area with four corner points",
        width: 600,
        height: 1304,
      },
    ],
  },
  {
    slug: "sun-tracker",
    name: "Sun Tracker",
    tagline: "Sun times, shadow lengths, map directions, and AR sky path.",
    summary:
      "See where the sun is now and where it will be on any day or location. Uses the NOAA solar algorithm locally with no account or ads.",
    icon: "/media/sun-tracker/icon.webp",
    stageBg: "#1a213d",
    stageAccent: "#f5b864",
    playStoreUrl:
      "https://play.google.com/store/apps/details?id=app.plainoss.suntracker",
    appStoreUrl: null,
    webAppUrl: null,
    githubUrl: `${REPO}/tree/main/apps/sun-tracker-mobile`,
    privacyUrl: `${REPO}/blob/main/docs/sun-tracker-privacy.md`,
    platforms: ["Android", "iOS soon"],
    permissions: "Optional location & camera",
    highlights: [
      "Live sky view colored by solar altitude with a draggable time ribbon.",
      "Map overlay showing sunrise, sunset, current bearing, and hourly shadow sweep.",
      "Daily altitude and full-year daylight charts including polar night and midnight sun.",
      "Compass-based AR sun path overlay with hour markers.",
    ],
    screenshots: [
      {
        src: "/media/sun-tracker/1.webp",
        caption: "Sky arc and daylight",
        alt: "Sun Tracker sky screen showing daylight arc, time ribbon, and sunrise/sunset times",
        width: 600,
        height: 1304,
      },
      {
        src: "/media/sun-tracker/2.webp",
        caption: "Map bearings and shadows",
        alt: "Sun Tracker map view displaying sun direction lines, hourly path, and shadow length",
        width: 600,
        height: 1304,
      },
      {
        src: "/media/sun-tracker/3.webp",
        caption: "Daylight and twilight charts",
        alt: "Sun Tracker full-year daylight chart, solstice dates, and twilight phases",
        width: 600,
        height: 1333,
      },
      {
        src: "/media/sun-tracker/4.webp",
        caption: "AR sky sun path",
        alt: "Sun Tracker AR sky view showing sun path curve and hourly markers",
        width: 600,
        height: 1304,
      },
      {
        src: "/media/sun-tracker/5.webp",
        caption: "Night sky and twilight",
        alt: "Sun Tracker dark night sky mode showing next sunrise and twilight phases",
        width: 600,
        height: 1304,
      },
    ],
  },
  {
    slug: "speedometer",
    name: "Speedometer",
    tagline: "GPS speed, floating overlay over maps, and windshield HUD.",
    summary:
      "Filtered GPS speedometer with four gauge styles, a floating bubble over navigation apps, mirrored HUD mode, and zero internet permission.",
    icon: "/media/speedometer/icon.webp",
    stageBg: "#0d0d0f",
    stageAccent: "#ffb444",
    playStoreUrl:
      "https://play.google.com/store/apps/details?id=app.plainoss.speedometer",
    appStoreUrl: null,
    webAppUrl: null,
    githubUrl: `${REPO}/tree/main/apps/speedometer-mobile`,
    privacyUrl: `${REPO}/blob/main/docs/speedometer-privacy.md`,
    platforms: ["Android", "iOS soon"],
    permissions: "GPS location (optional overlay) · No internet permission",
    highlights: [
      "Four gauge views: giant numerals, analog dial, moving tape, and ambient color.",
      "Floating speed window sits cleanly over Google Maps or other navigation apps.",
      "Mirrored windshield HUD mode with full-brightness OLED black screen.",
      "No internet permission at all—location and trip history stay strictly on your phone.",
    ],
    screenshots: [
      {
        src: "/media/speedometer/1.webp",
        caption: "Giant OLED numerals",
        alt: "Speedometer displaying 72 km/h in large white numerals on true black",
        width: 600,
        height: 1333,
      },
      {
        src: "/media/speedometer/2.webp",
        caption: "Analog dial gauge",
        alt: "Speedometer analog dial displaying 72 km/h with speed limit arc",
        width: 600,
        height: 1304,
      },
      {
        src: "/media/speedometer/3.webp",
        caption: "Moving tape & limit alert",
        alt: "Speedometer moving tape gauge highlighting 108 km/h above the 100 km/h limit",
        width: 600,
        height: 1304,
      },
      {
        src: "/media/speedometer/4.webp",
        caption: "Mirrored windshield HUD",
        alt: "Speedometer mirrored HUD mode for windshield reflection at night",
        width: 600,
        height: 1333,
      },
      {
        src: "/media/speedometer/5.webp",
        caption: "Local trip summary",
        alt: "Speedometer trip summary with distance, moving time, average speed, and speed chart",
        width: 600,
        height: 1333,
      },
    ],
  },
  {
    slug: "plain-tuner",
    name: "Plain Tuner",
    tagline: "Guitar, bass, ukulele, and chromatic pitch tuner.",
    summary:
      "Opens straight to a live listening tuner with dial, strobe, field, and trace meters. Pure Kotlin pitch engine with microphone-only access.",
    icon: "/media/plain-tuner/icon.webp",
    stageBg: "#0e1314",
    stageAccent: "#3ee08f",
    playStoreUrl:
      "https://play.google.com/store/apps/details?id=app.plainoss.tuner",
    appStoreUrl: null,
    webAppUrl: null,
    githubUrl: `${REPO}/tree/main/apps/guitar-tuner-mobile`,
    privacyUrl: `${REPO}/blob/main/docs/guitar-tuner-privacy.md`,
    platforms: ["Android", "iOS soon"],
    permissions: "Microphone only · No internet permission",
    highlights: [
      "Auto string detection with octave safety warnings so you never snap a string.",
      "Four pitch displays: everyday dial, fine strobe, full-screen field, and drift trace.",
      "Includes standard, Drop D, DADGAD, open tunings, 7-string, bass, ukulele, and custom sets.",
      "Adjustable A4 reference (415–466 Hz), reference tones, and zero network access.",
    ],
    screenshots: [
      {
        src: "/media/plain-tuner/1.webp",
        caption: "Needle dial & headstock",
        alt: "Plain Tuner dial showing D3 at -14 cents with headstock peg guide",
        width: 600,
        height: 1304,
      },
      {
        src: "/media/plain-tuner/2.webp",
        caption: "Strobe meter",
        alt: "Plain Tuner strobe view for high-precision setup and intonation",
        width: 600,
        height: 1304,
      },
      {
        src: "/media/plain-tuner/3.webp",
        caption: "Alternate tunings",
        alt: "Plain Tuner configured for Drop D guitar tuning",
        width: 600,
        height: 1304,
      },
      {
        src: "/media/plain-tuner/4.webp",
        caption: "Full-screen field view",
        alt: "Plain Tuner full-screen color field mode readable from a distance",
        width: 600,
        height: 1304,
      },
      {
        src: "/media/plain-tuner/5.webp",
        caption: "Pitch trace over time",
        alt: "Plain Tuner pitch trace graph showing stability over time",
        width: 600,
        height: 1304,
      },
    ],
  },
  {
    slug: "baby-monitor",
    name: "Baby Monitor",
    tagline: "Turn two phones into a private baby monitor over WebRTC.",
    summary:
      "Pair an old phone in the nursery with your own over end-to-end encrypted WebRTC. On-device cry detection, video on demand, and nothing recorded.",
    icon: "/media/baby-monitor/icon.webp",
    stageBg: "#12162d",
    stageAccent: "#f5be67",
    playStoreUrl:
      "https://play.google.com/store/apps/details?id=app.plainoss.babymonitor",
    appStoreUrl: null,
    webAppUrl: null,
    githubUrl: `${REPO}/tree/main/apps/baby-monitor-mobile`,
    privacyUrl: `${REPO}/blob/main/docs/baby-monitor-privacy.md`,
    platforms: ["Android", "iOS soon"],
    permissions: "Mic & camera · E2E encrypted WebRTC",
    highlights: [
      "On-device AI recognizes crying while filtering out fans and white noise.",
      "Video on demand, push-to-talk back, and remote night-light control.",
      "Disconnect alarm after 30 seconds offline plus nursery low-battery warning.",
      "QR or 6-digit pairing—no accounts, no cloud recording, open-source relay.",
    ],
    screenshots: [
      {
        src: "/media/baby-monitor/1.webp",
        caption: "Quiet listening screen",
        alt: "Baby Monitor parent phone showing Quiet status, live duration, and battery",
        width: 600,
        height: 1333,
      },
      {
        src: "/media/baby-monitor/2.webp",
        caption: "On-device cry alert",
        alt: "Baby Monitor alerting that the baby is crying with quick response controls",
        width: 600,
        height: 1304,
      },
      {
        src: "/media/baby-monitor/3.webp",
        caption: "Video on demand",
        alt: "Baby Monitor showing on-demand nursery camera feed with auto shut-off",
        width: 600,
        height: 1333,
      },
      {
        src: "/media/baby-monitor/4.webp",
        caption: "QR code pairing",
        alt: "Baby Monitor QR pairing screen to link two phones without an account",
        width: 600,
        height: 1304,
      },
    ],
  },
];

export const REPO_URL = REPO;

export function findAppBySlug(slug: string): PlainOssApp | undefined {
  return APPS.find((app) => app.slug === slug);
}
