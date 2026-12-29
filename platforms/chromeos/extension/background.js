// Solar for ChromeOS — Side Panel: the toolbar action opens Solar docked beside the active tab.
function enablePanelOnActionClick() {
  if (chrome.sidePanel && chrome.sidePanel.setPanelBehavior) {
    chrome.sidePanel.setPanelBehavior({ openPanelOnActionClick: true }).catch(function () {});
  }
}
chrome.runtime.onInstalled.addListener(enablePanelOnActionClick);
if (chrome.runtime.onStartup) chrome.runtime.onStartup.addListener(enablePanelOnActionClick);
enablePanelOnActionClick();

// Fallback: if panel-on-action-click behaviour is unavailable, open on click directly (user gesture).
if (chrome.action && chrome.action.onClicked) {
  chrome.action.onClicked.addListener(function (tab) {
    if (tab && tab.windowId != null && chrome.sidePanel && chrome.sidePanel.open) {
      chrome.sidePanel.open({ windowId: tab.windowId }).catch(function () {});
    }
  });
}
