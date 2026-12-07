// Optional secrets (wrangler secret put). Not in wrangler.jsonc, so declared here.
interface TurnSecrets {
  /** Cloudflare Realtime TURN key id. */
  TURN_KEY_ID?: string;
  /** Cloudflare Realtime TURN key API token. */
  TURN_KEY_API_TOKEN?: string;
}
interface Env extends TurnSecrets {}
declare namespace Cloudflare {
  interface Env extends TurnSecrets {}
}
