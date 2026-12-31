package pl.ekonomia;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/** Kwoty trzymane w groszach (long), bez bledow zaokraglen. */
public final class Kwota {
    public static final long MAX = 1_000_000_000_000L * 100; // bilion

    private Kwota() {}

    /** Przyjmuje np. "100", "12,50", "5k", "2m". Zwraca -1 dla blednej kwoty. */
    public static long parsuj(String s) {
        String t = s.trim().toLowerCase(Locale.ROOT).replace(',', '.');
        if (!t.matches("\\d{1,13}(\\.\\d{1,2})?[km]?")) return -1;
        long mnoznik = t.endsWith("k") ? 1_000 : t.endsWith("m") ? 1_000_000 : 1;
        if (mnoznik > 1) t = t.substring(0, t.length() - 1);
        BigDecimal grosze = new BigDecimal(t).multiply(BigDecimal.valueOf(mnoznik * 100));
        return grosze.compareTo(BigDecimal.valueOf(MAX)) > 0 ? -1 : grosze.longValue();
    }

    /** Kwota z Vaulta; -1 gdy ujemna, nieliczbowa lub za duza. */
    public static long zDouble(double d) {
        if (!Double.isFinite(d) || d < 0 || d > MAX / 100.0) return -1;
        return BigDecimal.valueOf(d).movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValue();
    }

    public static String tekst(long grosze, String waluta) {
        String s = String.format(Locale.US, "%,d", grosze / 100).replace(',', ' ');
        if (grosze % 100 != 0) s += String.format(Locale.US, ",%02d", grosze % 100);
        return s + waluta;
    }
}
