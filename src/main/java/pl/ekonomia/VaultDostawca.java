package pl.ekonomia;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.ServicePriority;

/** Implementacja interfejsu Economy z Vaulta przez Proxy (bez VaultAPI przy budowaniu). */
final class VaultDostawca implements InvocationHandler {
    private final EkonomiaPlugin plugin;
    private final Bank bank;
    private final Class<?> odpowiedz;

    private VaultDostawca(EkonomiaPlugin plugin, Bank bank, Class<?> odpowiedz) {
        this.plugin = plugin;
        this.bank = bank;
        this.odpowiedz = odpowiedz;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static boolean zarejestruj(EkonomiaPlugin plugin, Bank bank) {
        try {
            Plugin vault = Bukkit.getPluginManager().getPlugin("Vault");
            ClassLoader loader = vault.getClass().getClassLoader();
            Class ekonomia = Class.forName("net.milkbowl.vault.economy.Economy", true, loader);
            Class<?> odpowiedz = Class.forName("net.milkbowl.vault.economy.EconomyResponse", true, loader);
            Object proxy = Proxy.newProxyInstance(loader, new Class<?>[]{ekonomia},
                    new VaultDostawca(plugin, bank, odpowiedz));
            Bukkit.getServicesManager().register(ekonomia, proxy, plugin, ServicePriority.Highest);
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    private UUID konto(Object kto) {
        if (kto instanceof OfflinePlayer g) return g.getUniqueId();
        OfflinePlayer g = Bukkit.getOfflinePlayerIfCached(String.valueOf(kto));
        return g == null ? null : g.getUniqueId();
    }

    private Object wynik(long kwota, long saldo, boolean ok, String blad) throws Exception {
        Class<?> typ = Class.forName(odpowiedz.getName() + "$ResponseType", true, odpowiedz.getClassLoader());
        Object rodzaj = null;
        for (Object stala : typ.getEnumConstants()) {
            if (((Enum<?>) stala).name().equals(ok ? "SUCCESS" : "FAILURE")) rodzaj = stala;
        }
        return odpowiedz.getConstructor(double.class, double.class, typ, String.class)
                .newInstance(kwota / 100.0, saldo / 100.0, rodzaj, blad);
    }

    @Override
    public Object invoke(Object proxy, Method m, Object[] a) throws Throwable {
        String waluta = plugin.getConfig().getString("waluta", "$");
        switch (m.getName()) {
            case "equals": return proxy == a[0];
            case "hashCode": return System.identityHashCode(proxy);
            case "toString":
            case "getName": return "Ekonomia";
            case "isEnabled": return plugin.isEnabled();
            case "hasBankSupport": return false;
            case "fractionalDigits": return 2;
            case "currencyNamePlural":
            case "currencyNameSingular": return waluta;
            case "format": return Kwota.tekst(Math.round((double) a[0] * 100), waluta);
            case "getBanks": return List.of();
            case "hasAccount":
            case "createPlayerAccount": return konto(a[0]) != null;
            case "getBalance": {
                UUID id = konto(a[0]);
                return id == null ? 0.0 : bank.saldo(id) / 100.0;
            }
            case "has": {
                UUID id = konto(a[0]);
                long ile = Kwota.zDouble((double) a[a.length - 1]);
                return id != null && ile >= 0 && bank.saldo(id) >= ile;
            }
            case "depositPlayer":
            case "withdrawPlayer": {
                UUID id = konto(a[0]);
                long ile = Kwota.zDouble((double) a[a.length - 1]);
                if (id == null || ile < 0) return wynik(0, 0, false, "Nieznane konto lub zla kwota");
                boolean ok = m.getName().equals("depositPlayer") ? bank.dodaj(id, ile) : bank.pobierz(id, ile);
                if (ok && plugin.getConfig().getBoolean("webhook.logi-vault", true)) {
                    plugin.log("VAULT " + (m.getName().equals("depositPlayer") ? "+" : "-")
                            + Kwota.tekst(ile, waluta) + " " + plugin.nick(id)
                            + " (saldo: " + Kwota.tekst(bank.saldo(id), waluta) + ")");
                }
                return wynik(ok ? ile : 0, bank.saldo(id), ok, ok ? null : "Brak srodkow lub limit");
            }
            default:
                // operacje bankowe nie sa obslugiwane
                return wynik(0, 0, false, "Banki nie sa obslugiwane");
        }
    }
}
