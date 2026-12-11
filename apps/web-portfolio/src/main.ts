import "./styles.css";
import { APPS, REPO_URL, findAppBySlug, type PlainOssApp } from "./apps";

type ThemePref = "auto" | "light" | "dark";

const THEME_KEY = "plainoss-theme";

const ICONS = {
  brand: `<svg class="brand-mark" viewBox="0 0 32 32" aria-hidden="true">
    <rect width="32" height="32" rx="8" fill="currentColor"/>
    <rect x="7" y="7" width="7" height="7" rx="1.5" fill="var(--bg)"/>
    <rect x="18" y="7" width="7" height="7" rx="1.5" fill="var(--bg)" opacity=".65"/>
    <rect x="7" y="18" width="7" height="7" rx="1.5" fill="var(--bg)" opacity=".65"/>
    <rect x="18" y="18" width="7" height="7" rx="1.5" fill="var(--bg)" opacity=".35"/>
  </svg>`,
  play: `<svg viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
    <path d="M4.5 3.6c-.3.3-.5.8-.5 1.4v14c0 .6.2 1.1.5 1.4l.1.1 7.9-7.9v-.2L4.6 3.5l-.1.1zm10.6 10.6-2.6-2.6v-.2l2.6-2.6.1.1 3.1 1.8c.9.5.9 1.3 0 1.8l-3.1 1.8-.1-.1zM5.6 21l9.5-5.4-2.1-2.1L5.6 21zm0-18L13 10.5l2.1-2.1L5.6 3z"/>
  </svg>`,
  apple: `<svg viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
    <path d="M16.4 12.7c0-2 1.6-3 1.7-3.1-.9-1.4-2.4-1.6-2.9-1.6-1.2-.1-2.4.7-3 .7-.6 0-1.6-.7-2.6-.7-1.4 0-2.6.8-3.3 2-1.4 2.5-.4 6.1 1 8.1.7 1 1.5 2.1 2.5 2 1 0 1.4-.6 2.6-.6 1.2 0 1.6.6 2.6.6 1.1 0 1.8-1 2.4-2 .8-1.1 1.1-2.2 1.1-2.3-.1 0-2.1-.8-2.1-3.1zM14.3 6.5c.6-.7 1-1.7.8-2.7-.8 0-1.8.6-2.4 1.3-.5.6-1 1.6-.8 2.6.9.1 1.8-.5 2.4-1.2z"/>
  </svg>`,
  github: `<svg viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
    <path d="M12 2C6.48 2 2 6.58 2 12.26c0 4.53 2.87 8.37 6.84 9.73.5.09.68-.22.68-.49 0-.24-.01-.88-.01-1.72-2.78.62-3.37-1.37-3.37-1.37-.45-1.18-1.11-1.49-1.11-1.49-.91-.64.07-.63.07-.63 1 .07 1.53 1.06 1.53 1.06.89 1.56 2.34 1.11 2.91.85.09-.66.35-1.11.63-1.37-2.22-.26-4.56-1.14-4.56-5.08 0-1.12.39-2.04 1.03-2.76-.1-.26-.45-1.3.1-2.71 0 0 .84-.27 2.75 1.05A9.3 9.3 0 0 1 12 6.84c.85 0 1.71.12 2.51.35 1.91-1.32 2.75-1.05 2.75-1.05.55 1.41.2 2.45.1 2.71.64.72 1.03 1.64 1.03 2.76 0 3.95-2.34 4.82-4.57 5.07.36.32.68.94.68 1.9 0 1.37-.01 2.47-.01 2.81 0 .27.18.59.69.49A10.27 10.27 0 0 0 22 12.26C22 6.58 17.52 2 12 2z"/>
  </svg>`,
  globe: `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" aria-hidden="true">
    <circle cx="12" cy="12" r="9"/><path d="M3.6 9h16.8M3.6 15h16.8M12 3a13.5 13.5 0 0 1 0 18M12 3a13.5 13.5 0 0 0 0 18"/>
  </svg>`,
  check: `<svg viewBox="0 0 20 20" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
    <path d="M4.5 10.5 8 14l7.5-7.5"/>
  </svg>`,
  arrowRight: `<svg viewBox="0 0 20 20" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
    <path d="M4 10h12M11 5l5 5-5 5"/>
  </svg>`,
  arrowLeft: `<svg viewBox="0 0 20 20" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
    <path d="M16 10H4M9 5l-5 5 5 5"/>
  </svg>`,
};

function escapeHtml(text: string): string {
  return text
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;")
    .replaceAll("'", "&#39;");
}

function readStoredTheme(): ThemePref {
  try {
    const stored = localStorage.getItem(THEME_KEY);
    return stored === "light" || stored === "dark" ? stored : "auto";
  } catch {
    return "auto";
  }
}

let currentTheme: ThemePref = readStoredTheme();

function applyTheme(pref: ThemePref): void {
  currentTheme = pref;
  if (pref === "auto") {
    document.documentElement.removeAttribute("data-theme");
  } else {
    document.documentElement.setAttribute("data-theme", pref);
  }
  try {
    if (pref === "auto") {
      localStorage.removeItem(THEME_KEY);
    } else {
      localStorage.setItem(THEME_KEY, pref);
    }
  } catch {
    // Ignore storage errors (e.g. private browsing / blocked storage).
  }
}

function nextTheme(pref: ThemePref): ThemePref {
  if (pref === "auto") return "dark";
  if (pref === "dark") return "light";
  return "auto";
}

function themeLabel(pref: ThemePref): string {
  if (pref === "dark") return "Theme: Dark";
  if (pref === "light") return "Theme: Light";
  return "Theme: System";
}

function normalizePath(pathname: string): string {
  const trimmed = pathname.replace(/^\/+|\/+$/g, "");
  return trimmed ? `/${trimmed}` : "/";
}

function currentSlug(): string | null {
  const normalized = normalizePath(window.location.pathname);
  return normalized === "/" ? null : normalized.slice(1);
}

function renderHeader(theme: ThemePref): string {
  return `
    <header class="site-header">
      <div class="shell header-inner">
        <a class="brand-link" href="/" data-route="/">
          ${ICONS.brand}
          <span>PlainOSS</span>
        </a>
        <nav class="header-nav" aria-label="Primary">
          <a class="nav-link" href="${REPO_URL}" target="_blank" rel="noopener noreferrer">
            ${ICONS.github}
            <span>GitHub</span>
          </a>
          <button type="button" class="theme-btn" id="theme-toggle">
            ${themeLabel(theme)}
          </button>
        </nav>
      </div>
    </header>
  `;
}

function renderFooter(): string {
  return `
    <footer class="site-footer">
      <div class="shell footer-inner">
        <span>PlainOSS — MIT License. Free, open source, no ads or accounts.</span>
        <a href="${REPO_URL}" target="_blank" rel="noopener noreferrer">github.com/plainoss/plainoss</a>
      </div>
    </footer>
  `;
}

function renderOverview(): string {
  const cards = APPS.map((app, index) => {
    const first = app.screenshots[0];
    const second = app.screenshots[1];
    const isLastOdd = index === APPS.length - 1 && APPS.length % 2 === 1;
    const cardClass = isLastOdd ? "app-card featured-wide" : "app-card";
    return `
      <article class="${cardClass}">
        <a
          class="card-stage"
          href="/${app.slug}"
          data-route="/${app.slug}"
          style="--stage-bg:${app.stageBg};--stage-accent:${app.stageAccent}"
          aria-label="Inspect ${escapeHtml(app.name)} screenshots and details"
        >
          ${
            first
              ? `<div class="phone-frame primary">
                  <img src="${first.src}" alt="${escapeHtml(first.alt)}" loading="${index < 2 ? "eager" : "lazy"}" />
                </div>`
              : ""
          }
          ${
            second
              ? `<div class="phone-frame secondary">
                  <img src="${second.src}" alt="" loading="lazy" />
                </div>`
              : ""
          }
        </a>
        <div class="card-body">
          <div class="card-top">
            <img class="app-icon" src="${app.icon}" alt="" width="48" height="48" />
            <div class="card-title-group">
              <h2 class="card-title">
                <a href="/${app.slug}" data-route="/${app.slug}">${escapeHtml(app.name)}</a>
              </h2>
              <p class="platform-line">${escapeHtml(app.platforms.join(", "))}</p>
            </div>
          </div>
          <p class="card-desc">${escapeHtml(app.tagline)}</p>
          <div class="card-actions">
            <a
              class="btn btn-primary"
              href="${app.playStoreUrl}"
              target="_blank"
              rel="noopener noreferrer"
            >
              ${ICONS.play}
              <span>Google Play</span>
            </a>
            <a
              class="btn"
              href="${app.githubUrl}"
              target="_blank"
              rel="noopener noreferrer"
            >
              ${ICONS.github}
              <span>GitHub</span>
            </a>
            <a class="btn btn-ghost" href="/${app.slug}" data-route="/${app.slug}">
              <span>Details</span>
              ${ICONS.arrowRight}
            </a>
          </div>
        </div>
      </article>
    `;
  }).join("");

  return `
    <main id="main" tabindex="-1">
      <div class="shell">
        <section class="hero" aria-labelledby="hero-title">
          <h1 id="hero-title">PlainOSS</h1>
          <p class="hero-lead">Free, open-source apps. No ads, no accounts, no bloat.</p>
          <ul class="principles">
            <li>${ICONS.check}<span>MIT open source</span></li>
            <li>${ICONS.check}<span>Free forever</span></li>
            <li>${ICONS.check}<span>Zero ads or tracking</span></li>
            <li>${ICONS.check}<span>No accounts required</span></li>
          </ul>
        </section>
        <section class="app-grid" aria-label="PlainOSS apps">
          ${cards}
        </section>
      </div>
    </main>
  `;
}

function renderDetail(app: PlainOssApp): string {
  const shots = app.screenshots
    .map(
      (shot, idx) => `
      <figure class="shot-item">
        <button
          type="button"
          class="shot-trigger"
          data-shot-index="${idx}"
          aria-label="Enlarge screenshot ${idx + 1} of ${app.screenshots.length}: ${escapeHtml(shot.caption)}"
        >
          <img src="${shot.src}" alt="${escapeHtml(shot.alt)}" loading="${idx < 3 ? "eager" : "lazy"}" />
        </button>
        <figcaption class="shot-caption">${escapeHtml(shot.caption)}</figcaption>
      </figure>
    `,
    )
    .join("");

  const highlights = app.highlights
    .map((item) => `<li>${ICONS.check}<span>${escapeHtml(item)}</span></li>`)
    .join("");

  const others = APPS.filter((other) => other.slug !== app.slug)
    .map(
      (other) => `
      <a class="other-link" href="/${other.slug}" data-route="/${other.slug}">
        <img src="${other.icon}" alt="" width="36" height="36" />
        <span class="other-name">${escapeHtml(other.name)}</span>
      </a>
    `,
    )
    .join("");

  const iosButton = app.appStoreUrl
    ? `<a class="btn btn-primary" href="${app.appStoreUrl}" target="_blank" rel="noopener noreferrer">${ICONS.apple}<span>App Store</span></a>`
    : `<span class="btn btn-soon">${ICONS.apple}<span>iOS coming soon</span></span>`;

  const webButton = app.webAppUrl
    ? `<a class="btn" href="${app.webAppUrl}" target="_blank" rel="noopener noreferrer">${ICONS.globe}<span>Web app</span></a>`
    : "";

  return `
    <main id="main" tabindex="-1">
      <div class="shell">
        <div class="crumb-bar">
          <a class="back-link" href="/" data-route="/">
            ${ICONS.arrowLeft}
            <span>All apps</span>
          </a>
        </div>

        <section class="detail-hero">
          <div class="detail-head">
            <img class="detail-icon" src="${app.icon}" alt="" width="72" height="72" />
            <div class="detail-titles">
              <h1>${escapeHtml(app.name)}</h1>
              <p class="detail-tagline">${escapeHtml(app.summary)}</p>
            </div>
          </div>
          <div class="detail-actions">
            <a
              class="btn btn-primary"
              href="${app.playStoreUrl}"
              target="_blank"
              rel="noopener noreferrer"
            >
              ${ICONS.play}
              <span>Get on Google Play</span>
            </a>
            ${iosButton}
            <a
              class="btn"
              href="${app.githubUrl}"
              target="_blank"
              rel="noopener noreferrer"
            >
              ${ICONS.github}
              <span>Source on GitHub</span>
            </a>
            ${webButton}
          </div>
        </section>

        <section class="gallery-section" aria-labelledby="shots-heading">
          <h2 class="section-heading" id="shots-heading">Screenshots</h2>
          <div
            class="gallery-track"
            style="--stage-bg:${app.stageBg};--stage-accent:${app.stageAccent}"
          >
            ${shots}
          </div>
        </section>

        <section class="info-grid" aria-label="App details and privacy">
          <div>
            <h2 class="section-heading">What it does</h2>
            <ul class="highlights-list">${highlights}</ul>
          </div>
          <div>
            <h2 class="section-heading">Privacy and specs</h2>
            <div class="spec-card">
              <dl class="spec-list">
                <div class="spec-row"><dt>Price</dt><dd>Free</dd></div>
                <div class="spec-row"><dt>Ads & tracking</dt><dd>None</dd></div>
                <div class="spec-row"><dt>Account</dt><dd>Not required</dd></div>
                <div class="spec-row"><dt>Permissions</dt><dd>${escapeHtml(app.permissions)}</dd></div>
                <div class="spec-row"><dt>License</dt><dd>MIT</dd></div>
                <div class="spec-row">
                  <dt>Privacy policy</dt>
                  <dd><a href="${app.privacyUrl}" target="_blank" rel="noopener noreferrer">Read on GitHub</a></dd>
                </div>
              </dl>
            </div>
          </div>
        </section>

        <section class="other-apps" aria-labelledby="other-heading">
          <h2 class="section-heading" id="other-heading">More PlainOSS apps</h2>
          <div class="other-grid">${others}</div>
        </section>
      </div>
    </main>

    <dialog class="lightbox" id="lightbox" aria-labelledby="lightbox-title">
      <div class="lightbox-inner">
        <div class="lightbox-top">
          <span class="lightbox-title" id="lightbox-title" aria-live="polite" aria-atomic="true"></span>
          <button type="button" class="btn" id="lightbox-close">Close</button>
        </div>
        <img class="lightbox-img" id="lightbox-img" alt="" />
        <div class="lightbox-foot">
          <button type="button" class="btn" id="lightbox-prev">Previous</button>
          <span class="lightbox-count" id="lightbox-count" aria-live="polite" aria-atomic="true"></span>
          <button type="button" class="btn" id="lightbox-next">Next</button>
        </div>
      </div>
    </dialog>
  `;
}

function renderNotFound(): string {
  return `
    <main id="main" tabindex="-1">
      <div class="shell">
        <section class="hero" aria-labelledby="not-found-title">
          <h1 id="not-found-title">Page not found</h1>
          <p class="hero-lead">That page does not exist. Browse all PlainOSS apps instead.</p>
          <div>
            <a class="btn btn-primary" href="/" data-route="/">
              ${ICONS.arrowLeft}
              <span>All apps</span>
            </a>
          </div>
        </section>
      </div>
    </main>
  `;
}

function wireLightbox(app: PlainOssApp): void {
  const dialog = document.getElementById(
    "lightbox",
  ) as HTMLDialogElement | null;
  if (!dialog) return;

  const img = document.getElementById("lightbox-img") as HTMLImageElement;
  const title = document.getElementById("lightbox-title") as HTMLElement;
  const count = document.getElementById("lightbox-count") as HTMLElement;
  const closeBtn = document.getElementById(
    "lightbox-close",
  ) as HTMLButtonElement;
  const prevBtn = document.getElementById("lightbox-prev") as HTMLButtonElement;
  const nextBtn = document.getElementById("lightbox-next") as HTMLButtonElement;

  let activeIndex = 0;

  function show(index: number): void {
    activeIndex = (index + app.screenshots.length) % app.screenshots.length;
    const shot = app.screenshots[activeIndex];
    if (!shot) return;
    img.src = shot.src;
    img.alt = shot.alt;
    title.textContent = shot.caption;
    count.textContent = `${activeIndex + 1} / ${app.screenshots.length}`;
  }

  document
    .querySelectorAll<HTMLButtonElement>("[data-shot-index]")
    .forEach((btn) => {
      btn.addEventListener("click", () => {
        show(Number(btn.dataset.shotIndex));
        dialog.showModal();
      });
    });

  closeBtn.addEventListener("click", () => dialog.close());
  prevBtn.addEventListener("click", () => show(activeIndex - 1));
  nextBtn.addEventListener("click", () => show(activeIndex + 1));

  dialog.addEventListener("click", (event) => {
    if (event.target === dialog) dialog.close();
  });

  dialog.addEventListener("keydown", (event) => {
    if (event.key === "ArrowLeft") {
      event.preventDefault();
      show(activeIndex - 1);
    } else if (event.key === "ArrowRight") {
      event.preventDefault();
      show(activeIndex + 1);
    }
  });
}

let lastRenderedPath: string | null = null;

function render(
  options: { scrollTop?: boolean; focusMain?: boolean } = {},
): void {
  const root = document.getElementById("app");
  if (!root) return;

  applyTheme(currentTheme);

  const normalized = normalizePath(window.location.pathname);
  lastRenderedPath = normalized;

  const slug = currentSlug();
  const app = slug ? findAppBySlug(slug) : undefined;
  const isNotFound = slug !== null && !app;

  document.title = app
    ? `${app.name} — PlainOSS`
    : isNotFound
      ? "Page not found — PlainOSS"
      : "PlainOSS — Free, open-source apps";

  let canonical = document.querySelector<HTMLLinkElement>(
    'link[rel="canonical"]',
  );
  if (isNotFound) {
    canonical?.remove();
  } else {
    if (!canonical) {
      canonical = document.createElement("link");
      canonical.rel = "canonical";
      document.head.appendChild(canonical);
    }
    canonical.href = app
      ? `https://plainoss.app/${app.slug}`
      : "https://plainoss.app/";
  }

  const robots = document.querySelector<HTMLMetaElement>('meta[name="robots"]');
  if (robots) {
    robots.content = isNotFound ? "noindex, follow" : "index, follow";
  }

  root.innerHTML =
    renderHeader(currentTheme) +
    (app
      ? renderDetail(app)
      : isNotFound
        ? renderNotFound()
        : renderOverview()) +
    renderFooter();

  const toggle = document.getElementById("theme-toggle");
  if (toggle) {
    toggle.addEventListener("click", () => {
      const next = nextTheme(currentTheme);
      applyTheme(next);
      toggle.textContent = themeLabel(next);
    });
  }

  root.querySelectorAll<HTMLAnchorElement>("a[data-route]").forEach((link) => {
    link.addEventListener("click", (event) => {
      if (
        event.defaultPrevented ||
        event.metaKey ||
        event.ctrlKey ||
        event.shiftKey ||
        event.altKey ||
        event.button !== 0
      ) {
        return;
      }
      const target = link.dataset.route;
      if (!target) return;
      event.preventDefault();
      navigate(target);
    });
  });

  if (app) {
    wireLightbox(app);
  }

  if (options.scrollTop) {
    window.scrollTo({ top: 0, behavior: "instant" });
  }
  if (options.focusMain) {
    document.getElementById("main")?.focus({ preventScroll: true });
  }
}

function navigate(path: string): void {
  const target = normalizePath(path);
  if (
    normalizePath(window.location.pathname) === target &&
    !window.location.hash
  ) {
    return;
  }
  history.pushState({}, "", target);
  const run = () => render({ scrollTop: true, focusMain: true });
  const prefersReducedMotion = window.matchMedia(
    "(prefers-reduced-motion: reduce)",
  ).matches;
  if (
    !prefersReducedMotion &&
    "startViewTransition" in document &&
    typeof document.startViewTransition === "function"
  ) {
    document.startViewTransition(run);
  } else {
    run();
  }
}

window.addEventListener("popstate", () => {
  const normalized = normalizePath(window.location.pathname);
  if (normalized === lastRenderedPath) return;
  render({ scrollTop: false, focusMain: true });
});

render();
