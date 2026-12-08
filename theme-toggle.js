const META_SELECTOR = 'meta[name="color-scheme"]';
const STORAGE_KEY = "color-scheme";
const darkQuery = window.matchMedia("(prefers-color-scheme: dark)");

function getSystemScheme() {
  return darkQuery.matches ? "dark" : "light";
}

function getStoredScheme() {
  try {
    const v = localStorage.getItem(STORAGE_KEY);
    return v === "light" || v === "dark" ? v : null;
  } catch {
    return null;
  }
}

function getRenderedScheme() {
  return getStoredScheme() ?? getSystemScheme();
}

function syncMetaAndButton(btn) {
  const stored = getStoredScheme();
  const meta = document.querySelector(META_SELECTOR);
  if (meta) {
    meta.content = stored ?? "light dark";
  }

  const active = getRenderedScheme();
  if (btn) {
    const nextLabel = active === "dark" ? "Tema Terang" : "Tema Gelap";
    btn.textContent = active === "dark" ? "☀ Terang" : "☾ Gelap";
    btn.setAttribute("aria-label", `Aktifkan ${nextLabel}`);
    btn.setAttribute("aria-pressed", String(active === "dark"));
  }

  window.dispatchEvent(new CustomEvent("ulbi-theme-change", { detail: { theme: active } }));
}

export function initThemeToggle(buttonId = "themeToggle") {
  const btn = document.getElementById(buttonId);
  syncMetaAndButton(btn);

  if (btn) {
    btn.addEventListener("click", () => {
      const target = getRenderedScheme() === "dark" ? "light" : "dark";
      try {
        if (target === getSystemScheme()) {
          localStorage.removeItem(STORAGE_KEY);
        } else {
          localStorage.setItem(STORAGE_KEY, target);
        }
      } catch {
        // Ignore storage errors; still apply to meta for this session.
        const meta = document.querySelector(META_SELECTOR);
        if (meta) meta.content = target;
      }
      syncMetaAndButton(btn);
    });
  }

  darkQuery.addEventListener("change", () => syncMetaAndButton(btn));
  window.addEventListener("storage", (e) => {
    if (e.key === STORAGE_KEY) syncMetaAndButton(btn);
  });
}
