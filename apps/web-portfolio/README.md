# PlainOSS Portfolio (`plainoss.app`)

Lightweight static portfolio listing all PlainOSS apps with screenshot showcases, Google Play links, iOS readiness, and GitHub source links.

## Commands

```bash
# Local dev server (http://127.0.0.1:3001)
pnpm --filter web-portfolio dev

# Re-sync and optimize app icons and Play Store screenshots to public/media/
pnpm --filter web-portfolio sync-media

# Typecheck, test, and build static dist/
pnpm --filter web-portfolio typecheck
pnpm --filter web-portfolio test
pnpm --filter web-portfolio build

# Deploy to https://plainoss.app/ via Cloudflare Workers static assets
pnpm --filter web-portfolio deploy
```
