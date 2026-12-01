package com.eva.evagita;

/** Explicit synthetic fixture reference only; never a production trust source. */
public final class SyntheticEmailKeys {
    private SyntheticEmailKeys() {}
    public static String fingerprint(String key) {
        try { return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(java.util.Base64.getDecoder().decode(key))); }
        catch (Exception invalid) { throw new IllegalStateException("Invalid synthetic fixture"); }
    }
}
