package com.axuan.vivoquickshare;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class ChannelSelection {
    private static final int BAND_24 = 1;
    private static final int BAND_5 = 2;
    private static final int BAND_6 = 8;
    private static final int SOCIAL_24 = 6;

    // Preserve the provider's ordering and regulatory checks. An isolated
    // channel 6 can be the provider's fallback after excluding all 5 GHz
    // channels. In that case we cannot safely invent a new candidate.
    static List<?> select(int mhz, List<?> mlo, List<?> requested, boolean dbs) {
        if (!dbs || mlo == null || requested == null || requested.isEmpty()) return requested;
        boolean on24 = mhz >= 2400 && mhz <= 2495;
        boolean on5 = mhz >= 5000 && mhz < 5900;
        if (!on24 && !on5) return requested;
        for (Object band : mlo) {
            if (!(band instanceof Integer)) return requested;
            int id = (Integer) band;
            if (id != BAND_24 && id != BAND_5 && id != BAND_6) return requested;
            if (on24 && (id == BAND_5 || id == BAND_6) || on5 && id == BAND_24) return requested;
        }
        List<Integer> five = new ArrayList<>(2);
        for (Object value : requested) {
            if (!(value instanceof Integer)) return requested;
            int channel = (Integer) value;
            if (channel == 44 || channel == 149) five.add(channel);
            else if (channel != SOCIAL_24) return requested;
        }
        if (five.isEmpty()) return requested;
        if (on5) return Collections.singletonList(SOCIAL_24);
        return five.size() == requested.size() ? requested : Collections.unmodifiableList(five);
    }

    private ChannelSelection() {}
}
