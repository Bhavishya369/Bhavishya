// KEEP until 2027-07-14: Required for push delivery to subscribers
// that still reference an older service worker URL.
importScripts('https://cdn.onesignal.com/sdks/web/v16/OneSignalSDK.sw.js');
importScripts('./site-cache-worker.js?v=6');
