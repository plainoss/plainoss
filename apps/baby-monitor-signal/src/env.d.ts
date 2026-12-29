// Optional secrets (wrangler secret put). Not in wrangler.jsonc, so declared here.
interface TurnSecrets {
  /** Cloudflare Realtime TURN key id. */
  TURN_KEY_ID?: string;
  /** Cloudflare Realtime TURN key API token. */
  TURN_KEY_API_TOKEN?: string;
}
interface ApnsSecrets {
  /** Apple Push Notification service 10-character Key ID. */
  APNS_KEY_ID?: string;
  /** Apple Developer 10-character Team ID. */
  APNS_TEAM_ID?: string;
  /** PKCS#8 EC P-256 private key (.p8 PEM contents). */
  APNS_PRIVATE_KEY?: string;
  /** App bundle identifier used as apns-topic (default: app.plainoss.babymonitor). */
  APNS_BUNDLE_ID?: string;
  /** Set to "true" to default pushes to api.sandbox.push.apple.com. */
  APNS_USE_SANDBOX?: string;
}
interface Env extends TurnSecrets, ApnsSecrets {}
declare namespace Cloudflare {
  interface Env extends TurnSecrets, ApnsSecrets {}
}
