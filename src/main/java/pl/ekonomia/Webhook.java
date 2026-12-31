package pl.ekonomia;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

/** Logi na Discorda: zbierane w kolejce i wysylane paczkami w osobnym watku. */
final class Webhook {
    private static final DateTimeFormatter CZAS = DateTimeFormatter.ofPattern("dd.MM HH:mm:ss");
    private static final int LIMIT_ZNAKOW = 1900; // Discord przyjmuje do 2000
    private static final int LIMIT_KOLEJKI = 1000;

    private final URI adres;
    private final Logger log;
    private final Deque<String> kolejka = new ArrayDeque<>();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final ScheduledExecutorService watek = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "Ekonomia-webhook");
        t.setDaemon(true);
        return t;
    });
    private long czekajDo;
    private boolean zgloszonoBlad;

    Webhook(String url, Logger log) {
        this.adres = URI.create(url);
        this.log = log;
        watek.scheduleWithFixedDelay(this::wyslijPaczke, 2, 2, TimeUnit.SECONDS);
    }

    void dodaj(String tekst) {
        String linia = "[" + LocalDateTime.now().format(CZAS) + "] "
                + tekst.replace("`", "'");
        if (linia.length() > LIMIT_ZNAKOW) linia = linia.substring(0, LIMIT_ZNAKOW);
        synchronized (kolejka) {
            if (kolejka.size() >= LIMIT_KOLEJKI) kolejka.pollFirst();
            kolejka.addLast(linia);
        }
    }

    /** Wysyla jedna paczke. Zwraca true, gdy poszla. */
    private boolean wyslijPaczke() {
        if (System.currentTimeMillis() < czekajDo) return false;
        StringBuilder paczka = new StringBuilder();
        int ile = 0;
        synchronized (kolejka) {
            for (String linia : kolejka) {
                if (paczka.length() + linia.length() + 1 > LIMIT_ZNAKOW) break;
                paczka.append(linia).append('\n');
                ile++;
            }
        }
        if (ile == 0) return false;
        try {
            String json = "{\"content\":" + json("```\n" + paczka + "```")
                    + ",\"allowed_mentions\":{\"parse\":[]}}";
            HttpRequest zapytanie = HttpRequest.newBuilder(adres)
                    .timeout(Duration.ofSeconds(5))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json))
                    .build();
            HttpResponse<String> odp = http.send(zapytanie, HttpResponse.BodyHandlers.ofString());
            int kod = odp.statusCode();
            if (kod == 429) { // za czesto: poczekaj i sprobuj ponownie
                double sekundy = odp.headers().firstValue("Retry-After").map(Double::parseDouble).orElse(5.0);
                czekajDo = System.currentTimeMillis() + (long) (sekundy * 1000);
                return false;
            }
            if (kod >= 500) return blad("Discord odpowiedzial kodem " + kod);
            usun(ile);
            if (kod >= 300) return blad("Webhook odrzucony (kod " + kod + "), sprawdz adres w config.yml");
            zgloszonoBlad = false;
            return true;
        } catch (IOException e) {
            return blad("Brak polaczenia z Discordem: " + e.getClass().getSimpleName());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (RuntimeException e) {
            usun(ile);
            return blad("Blad webhooka: " + e.getClass().getSimpleName());
        }
    }

    private void usun(int ile) {
        synchronized (kolejka) {
            for (int i = 0; i < ile; i++) kolejka.pollFirst();
        }
    }

    // ostrzezenie tylko raz, zeby nie zasmiecac konsoli; adresu nie wypisujemy (jest tajny)
    private boolean blad(String opis) {
        if (!zgloszonoBlad) log.warning(opis);
        zgloszonoBlad = true;
        return false;
    }

    /** Przy wylaczaniu serwera dosyla to, co zostalo (maks. kilka paczek). */
    void zamknij() {
        watek.shutdown();
        try {
            if (watek.awaitTermination(6, TimeUnit.SECONDS)) {
                for (int i = 0; i < 3 && wyslijPaczke(); i++) { }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        http.shutdownNow();
    }

    private static String json(String s) {
        StringBuilder w = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') w.append('\\').append(c);
            else if (c < 0x20) w.append(String.format("\\u%04x", (int) c));
            else w.append(c);
        }
        return w.append('"').toString();
    }
}
