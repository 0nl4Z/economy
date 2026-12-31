package pl.ekonomia;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.configuration.file.YamlConfiguration;

/** Salda w konta.yml. Metody synchronizowane, bo Vault bywa wolany z innych watkow. */
public final class Bank {
    public record Wpis(String nick, long grosze) {}

    private final EkonomiaPlugin plugin;
    private final File plik;
    private final YamlConfiguration yml;
    private boolean zmienione;

    public Bank(EkonomiaPlugin plugin) {
        this.plugin = plugin;
        this.plik = new File(plugin.getDataFolder(), "konta.yml");
        this.yml = YamlConfiguration.loadConfiguration(plik);
    }

    public synchronized long saldo(UUID id) {
        return yml.getLong(id + ".grosze", Math.max(0, plugin.getConfig().getLong("start", 500)) * 100);
    }

    public synchronized boolean ustaw(UUID id, long grosze) {
        if (grosze < 0 || grosze > Kwota.MAX) return false;
        yml.set(id + ".grosze", grosze);
        zmienione = true;
        return true;
    }

    public synchronized boolean dodaj(UUID id, long grosze) {
        return grosze >= 0 && ustaw(id, saldo(id) + grosze);
    }

    public synchronized boolean pobierz(UUID id, long grosze) {
        return grosze >= 0 && saldo(id) >= grosze && ustaw(id, saldo(id) - grosze);
    }

    public synchronized boolean przelej(UUID od, UUID cel, long grosze) {
        if (saldo(cel) + grosze > Kwota.MAX || !pobierz(od, grosze)) return false;
        return dodaj(cel, grosze);
    }

    public synchronized void zarejestruj(UUID id, String nick) {
        yml.set(id + ".nick", nick);
        ustaw(id, saldo(id));
    }

    public synchronized List<Wpis> najbogatsi() {
        List<Wpis> lista = new ArrayList<>();
        for (String id : yml.getKeys(false)) {
            String nick = yml.getString(id + ".nick");
            if (nick != null) lista.add(new Wpis(nick, yml.getLong(id + ".grosze", 0)));
        }
        lista.sort(Comparator.comparingLong(Wpis::grosze).reversed());
        return lista.subList(0, Math.min(10, lista.size()));
    }

    public synchronized void zapisz() {
        if (!zmienione) return;
        try {
            File tmp = new File(plik.getPath() + ".tmp");
            yml.save(tmp);
            Files.move(tmp.toPath(), plik.toPath(), StandardCopyOption.REPLACE_EXISTING);
            zmienione = false;
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Nie mozna zapisac konta.yml", e);
        }
    }
}
