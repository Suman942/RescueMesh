# Android architecture

![Android Clean Architecture](diagrams/images/03-android.svg)

- **Presentation.** Compose and Material 3 screens observe immutable ViewModel state via Flow. Onboarding, SOS, history and peers are distinct screens. Permission requests and settings deep links stay at the Android boundary.
- **Domain.** Use cases create a validated SOS, opt in to a mesh session, read history and expose delivery evidence. SOS closure after submission is server-side only.
- **Data.** Repositories map Room records to the domain and call the SDK, location provider and gateway API. Hilt supplies dependencies. Retrofit and OkHttp perform HTTPS. Kotlinx Serialization handles typed JSON.
- **Session.** A user starts and stops an active session. Start from visible UI and show a persistent notification with a stop action. Validate foreground-service type and permissions against the target Android SDK before implementation. Bluetooth/Wi-Fi and location permissions vary by API level. A denial has a specific UI recovery path. [Foreground service types](https://developer.android.com/develop/background-work/services/fgs/service-types)
- **Location.** Attempt an on-device fix with an 8-second deadline. Include accuracy and capture time, flag stale fixes or omit location. A fix is optional.
- **Gateway.** Enqueue unique network-constrained WorkManager work and also trigger when an active session detects validated internet. Model network availability as a hint. One DB claim lease per item prevents concurrent upload; expired leases recover on restart.
- **Room boundary.** SDK supplies its table definitions and DAO adapters, the app provides one database and a transaction runner so origin SOS and SDK queue commits are atomic. UI and app domain never access Nearby endpoint IDs.

Retain the proposed stack. Hilt and Clean Architecture stay lightweight with boundaries around UI, domain, data and radio lifecycle. Avoid a use case for every field read.
