// A tab left open across a release asks for screen files that are gone. Reloading once brings in the new release.
const KEY = "reloaded-for-release";

// A browser also drops half-loaded files when somebody leaves the page. Reloading then would cancel where they are
// going, and an error would flash on the way out.
let leaving = false;
window.addEventListener("beforeunload", () => (leaving = true));

/** Loads a screen's file. If that fails, reloads the page; if it failed a minute ago too, lets the error show. */
export async function loadScreen<T>(load: () => Promise<T>): Promise<T> {
  try {
    return await load();
  } catch (error) {
    if (leaving) {
      await new Promise((resolve) => setTimeout(resolve, 3000)); // normally the page is gone before this ends
      leaving = false;
    }
    if (Date.now() - Number(sessionStorage.getItem(KEY) ?? 0) > 60_000) {
      sessionStorage.setItem(KEY, String(Date.now()));
      window.location.reload();
      return new Promise<T>(() => undefined);
    }
    throw error;
  }
}
