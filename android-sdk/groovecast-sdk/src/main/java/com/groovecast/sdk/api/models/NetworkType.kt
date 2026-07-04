package com.groovecast.sdk.api.models

// Using a dedicated object instead of an enum avoids serialization edge-cases
// and keeps the public API backwards-compatible if new types are added later.
public object NetworkType {
    public const val WIFI:      String = "WIFI"
    public const val CELLULAR:  String = "CELLULAR"
    public const val ETHERNET:  String = "ETHERNET"
    public const val NONE:      String = "NONE"
    public const val UNKNOWN:   String = "UNKNOWN"
}
