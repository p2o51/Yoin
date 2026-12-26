/// Yoin's own MusicKit developer-token service (Android YoinTokenService.kt).
/// Public on purpose: it hands out short-lived developer tokens, nothing
/// account-specific. The setup page offers it as the default endpoint.
library;

const yoinAppleMusicTokenServiceUrl = 'https://token.gojyuplus.com/token';

/// The same service's first address. Mainland China blocks `*.workers.dev`,
/// so it is only the fallback (YOI-165).
const _workersUrl = 'https://yoin-apple-music-token.p2o51willam.workers.dev/token';

/// Whether an account's [endpoint] is Yoin's service: accounts connected
/// before YOI-165 kept the old address.
bool isYoinAppleMusicTokenService(String endpoint) {
  final uri = Uri.tryParse(endpoint.trim());
  return uri == Uri.parse(yoinAppleMusicTokenServiceUrl) || uri == Uri.parse(_workersUrl);
}

/// The addresses to ask for an account's [endpoint], in order: Yoin's service
/// has two, a user's own service the one that was entered.
List<String> appleMusicTokenAddresses(String endpoint) =>
    isYoinAppleMusicTokenService(endpoint) ? const [yoinAppleMusicTokenServiceUrl, _workersUrl] : [endpoint];

/// [endpoint], with Yoin's service under its present address.
String currentAppleMusicTokenEndpoint(String endpoint) =>
    isYoinAppleMusicTokenService(endpoint) ? yoinAppleMusicTokenServiceUrl : endpoint;
