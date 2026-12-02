package com.asifkarim.invoiceagent.invoice;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public final class VendorNormalizer {

    private static final Pattern NON_ALNUM = Pattern.compile("[^a-z0-9\\s]");
    private static final Pattern MULTI_SPACE = Pattern.compile("\\s+");
    private static final Set<String> LEGAL_SUFFIXES = Set.of(
        "inc", "incorporated", "llc", "ltd", "limited", "corp", "corporation",
        "co", "company", "llp", "lp", "plc", "gmbh", "sarl", "sa", "pty"
    );

    private VendorNormalizer() {
    }

    public static String normalize(String vendorName) {
        if (vendorName == null || vendorName.isBlank()) {
            return null;
        }
        String cleaned = NON_ALNUM.matcher(vendorName.toLowerCase(Locale.ROOT)).replaceAll(" ");
        String[] tokens = MULTI_SPACE.matcher(cleaned.trim()).replaceAll(" ").split(" ");
        StringBuilder sb = new StringBuilder();
        for (String token : tokens) {
            if (!token.isEmpty() && !LEGAL_SUFFIXES.contains(token)) {
                if (!sb.isEmpty()) {
                    sb.append(' ');
                }
                sb.append(token);
            }
        }
        String result = sb.toString().trim();
        return result.isEmpty() ? null : (result.length() <= 255 ? result : result.substring(0, 255));
    }
}
