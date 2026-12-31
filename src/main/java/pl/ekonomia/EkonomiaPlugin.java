package pl.ekonomia;

import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

public final class EkonomiaPlugin extends JavaPlugin implements Listener {
    private Bank bank;
    private volatile Webhook webhook;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        String url = getConfig().getString("webhook.url", "").trim();
        if (url.startsWith("https://")) {
            try {
                webhook = new Webhook(url, getLogger());
                webhook.dodaj("Ekonomia włączona.");
            } catch (IllegalArgumentException e) {
                getLogger().warning("Zły adres webhooka w config.yml, logi na Discorda wyłączone.");
            }
        } else if (!url.isEmpty()) {
            getLogger().warning("Adres webhooka musi zaczynać się od https://");
        }
        bank = new Bank(this);
        if (!VaultDostawca.zarejestruj(this, bank)) {
            getLogger().severe("Nie znaleziono API Vault!");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getOnlinePlayers().forEach(p -> bank.zarejestruj(p.getUniqueId(), p.getName()));
        getServer().getScheduler().runTaskTimer(this, () -> bank.zapisz(), 600L, 600L);
    }

    @Override
    public void onDisable() {
        if (bank != null) bank.zapisz();
        if (webhook != null) {
            webhook.dodaj("Ekonomia wyłączona.");
            webhook.zamknij();
            webhook = null;
        }
    }

    /** Wpis do logow na Discordzie (nic nie robi, gdy webhook nie jest ustawiony). */
    void log(String tekst) {
        Webhook w = webhook;
        if (w != null) w.dodaj(tekst);
    }

    String nick(java.util.UUID id) {
        String n = Bukkit.getOfflinePlayer(id).getName();
        return n != null ? n : id.toString();
    }

    @EventHandler
    public void wejscie(PlayerJoinEvent e) {
        bank.zarejestruj(e.getPlayer().getUniqueId(), e.getPlayer().getName());
    }

    private String kwota(long grosze) {
        return Kwota.tekst(grosze, getConfig().getString("waluta", "$"));
    }

    private static void napisz(CommandSender s, String t) {
        s.sendMessage(Component.text(t, NamedTextColor.GOLD));
    }

    @Override
    public boolean onCommand(CommandSender nadawca, Command komenda, String label, String[] args) {
        switch (komenda.getName()) {
            case "kasa" -> {
                OfflinePlayer cel = args.length > 0 ? Bukkit.getOfflinePlayerIfCached(args[0])
                        : nadawca instanceof Player p ? p : null;
                if (cel == null) napisz(nadawca, "Nie znaleziono gracza.");
                else napisz(nadawca, (args.length > 0 ? "Kasa " + args[0] : "Twoja kasa") + ": "
                        + kwota(bank.saldo(cel.getUniqueId())));
            }
            case "przelej" -> {
                if (args.length != 2) return false;
                if (!(nadawca instanceof Player p)) {
                    napisz(nadawca, "Tylko dla graczy.");
                    return true;
                }
                Player cel = Bukkit.getPlayerExact(args[0]);
                long ile = Kwota.parsuj(args[1]);
                if (cel == null || cel.getUniqueId().equals(p.getUniqueId())) {
                    napisz(p, "Nie ma takiego gracza online.");
                } else if (ile <= 0 || !bank.przelej(p.getUniqueId(), cel.getUniqueId(), ile)) {
                    napisz(p, "Zła kwota lub za mało pieniędzy.");
                } else {
                    napisz(p, "Przelano " + kwota(ile) + " do " + cel.getName() + ".");
                    napisz(cel, p.getName() + " przelał Ci " + kwota(ile) + ".");
                    log("PRZELEW " + p.getName() + " -> " + cel.getName() + ": " + kwota(ile)
                            + " (salda: " + kwota(bank.saldo(p.getUniqueId())) + " / "
                            + kwota(bank.saldo(cel.getUniqueId())) + ")");
                }
            }
            case "bogacze" -> {
                List<Bank.Wpis> top = bank.najbogatsi();
                napisz(nadawca, "Najbogatsi gracze:");
                for (int i = 0; i < top.size(); i++) {
                    napisz(nadawca, (i + 1) + ". " + top.get(i).nick() + " - " + kwota(top.get(i).grosze()));
                }
            }
            case "ekonomia" -> {
                if (args.length != 3) return false;
                OfflinePlayer cel = Bukkit.getOfflinePlayerIfCached(args[1]);
                long ile = Kwota.parsuj(args[2]);
                if (cel == null || ile < 0) {
                    napisz(nadawca, "Nieznany gracz lub zła kwota.");
                    return true;
                }
                boolean ok = switch (args[0].toLowerCase()) {
                    case "daj" -> bank.dodaj(cel.getUniqueId(), ile);
                    case "zabierz" -> bank.pobierz(cel.getUniqueId(), ile);
                    case "ustaw" -> bank.ustaw(cel.getUniqueId(), ile);
                    default -> false;
                };
                if (ok) log("ADMIN " + nadawca.getName() + ": " + args[0].toLowerCase() + " " + args[1] + " "
                        + kwota(ile) + " (saldo: " + kwota(bank.saldo(cel.getUniqueId())) + ")");
                napisz(nadawca, (ok ? "Gotowe. " : "Nie udało się. ") + "Kasa " + args[1] + ": "
                        + kwota(bank.saldo(cel.getUniqueId())));
            }
            default -> { return false; }
        }
        return true;
    }
}
