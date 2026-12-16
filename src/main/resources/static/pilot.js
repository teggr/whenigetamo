// Let the owner finish typing before a background refresh replaces a decision.
function protectEditor(event) {
  const panel = event.detail.elt;
  if (panel.matches(".prompt") && (document.querySelector("details[open] form") || panel.contains(document.activeElement))) {
    event.preventDefault();
  }
}
document.addEventListener("htmx:beforeRequest", protectEditor);
document.addEventListener("htmx:beforeSwap", protectEditor);

function reportFailure(event) {
  const source = event.detail.elt;
  const alert = source.querySelector("[role=alert]");
  if (!alert) return;
  const xhr = event.detail.xhr;
  let message = "Couldn’t refresh. Reload the page to try again.";
  if (source.method === "post") {
    message = "Couldn’t save. Try again.";
    if (xhr.status === 403) message = "Session expired. Reload this page before saving.";
    if (xhr.status === 413) message = "Choose a PDF up to 8 MB.";
    if (xhr.getResponseHeader("Content-Type")?.includes("application/problem+json")) {
      message = JSON.parse(xhr.responseText).detail || message;
    }
  }
  alert.textContent = message;
}
document.addEventListener("htmx:responseError", reportFailure);
document.addEventListener("htmx:sendError", reportFailure);
