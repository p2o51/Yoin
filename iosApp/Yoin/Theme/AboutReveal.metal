#include <metal_stdlib>
#include <SwiftUI/SwiftUI_Metal.h>
using namespace metal;

/// The AI About's reveal front (AboutGenerating.swift, AboutMotion.contentAlpha): the block's content shows above the
/// front under a soft edge, its placeholder below. `bounds` is the view's bounding rect, `front` 0…1, `edge` the soft
/// edge's height (pt), `side` 1 for the content, 0 for the placeholder.
[[ stitchable ]] half4 yoinAboutReveal(float2 position, half4 color, float4 bounds, float front, float edge, float side) {
    float height = bounds.w;
    float y = position.y - bounds.y;
    float at = clamp(front, 0.0, 1.0) * (height + edge);
    float a = clamp((at - y) / max(edge, 0.001), 0.0, 1.0);
    if (side < 0.5) {
        a = 1.0 - a;
    }
    return color * half(a);
}
