// HttpTransport over the system's HTTP library (looked up at run time).
#pragma once

#include "http_source.h"

namespace yoin::sing {

// The process's; null where the system has none.
HttpTransport *TheTransport();

} // namespace yoin::sing
