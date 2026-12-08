# Zungun Chat

The installable chat lives at `/chat/`.

- Internet chat uses Zungun's identity, conversations, persistent messages and live updates.
- Create a profile with a display name. Share your pairing code, or enter another person's code to start a Zungun conversation.
- The service worker caches the static chat shell. The local outbox can retain messages while an already-authenticated page is offline, then retry them after connectivity returns.
- Offline operation is limited: identity creation, session restoration after a reload, conversation discovery, and delivery require the server. The service worker does not cache authenticated API responses or message history.
- The PWA is an HTTPS Worker client and is not a satellite transport. It must not claim satellite-only connectivity.
- The native Android satellite-only route is a separate experimental path: it requires an Android-exposed satellite IP network, a supported handset/carrier/region and a real provider plan. Source code or CI alone is not proof of a live satellite link.
- A queued message is not a delivered message.

