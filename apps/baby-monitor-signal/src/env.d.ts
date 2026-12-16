// Optional secrets (wrangler secret put). Not in wrangler.jsonc, so declared here.
interface TurnSecrets {
  /** Cloudflare Realtime TURN key id. */
  TURN_KEY_ID?: string;
  /** Cloudflare Realtime TURN key API token. */
  TURN_KEY_API_TOKEN?: string;
}

interface ApnsSecrets {
  /** Apple Push Notification service .p8 private key (PEM or base64 PKCS8 body). */
  APNS_PRIVATE_KEY?: string;
  /** 10-character APNs key ID. */
  APNS_KEY_ID?: string;
  /** 10-character Apple Developer Team ID (also used for Universal Links AASA). */
  APNS_TEAM_ID?: string;
  /** App bundle ID used as apns-topic and AASA appID suffix (defaults to app.plainoss.babymonitor). */
  APNS_BUNDLE_ID?: string;
  /** Optional Team ID override for Universal Links AASA (defaults to APNS_TEAM_ID). */
  APPLE_TEAM_ID?: string;
}

interface Env extends TurnSecrets, ApnsSecrets {}
declare namespace Cloudflare {
  interface Env extends TurnSecrets, ApnsSecrets {}
}
