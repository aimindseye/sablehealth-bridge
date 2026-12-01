package io.github.aimindseye.sablehealthbridge

internal enum class ProvenanceRoute(
    val suffix: String,
    val family: String?,
) {
    ORIGINAL("", null),
    GOOGLE_WEARABLES(":reconcile", "google-wearables"),
    GOOGLE_SOURCES(":reconcile", "google-sources"),
    ALL_SOURCES(":reconcile", "all-sources"),
}
