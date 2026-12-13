package ru.myserver.combatblock;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

/** После удара игрок 30 секунд в бою. Выход в это время означает смерть. */
public final class CombatBlockPlugin extends JavaPlugin implements Listener {

    private static final class Fight {
        long until;
        final BossBar bar = BossBar.bossBar(Component.empty(), 1f, BossBar.Color.RED, BossBar.Overlay.PROGRESS);
    }

    private final Map<UUID, Fight> fights = new HashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getServer().getPluginManager().registerEvents(this, this);
        Bukkit.getScheduler().runTaskTimer(this, this::tick, 10L, 10L);
    }

    @Override
    public void onDisable() {
        Bukkit.getOnlinePlayers().forEach(this::end);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length != 1 || !args[0].equalsIgnoreCase("reload")) return false;
        reloadConfig();
        sender.sendMessage(Component.text("CombatBlock: конфиг перезагружен.", NamedTextColor.GREEN));
        return true;
    }

    private long duration() { return Math.max(1, getConfig().getInt("seconds", 30)) * 1000L; }

    private void tag(Player p) {
        if (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR
                || p.hasPermission("combatblock.bypass")
                || getConfig().getStringList("disabled-worlds").contains(p.getWorld().getName())) return;
        Fight f = fights.get(p.getUniqueId());
        if (f == null) {
            f = new Fight();
            fights.put(p.getUniqueId(), f);
            p.showBossBar(f.bar);
            p.sendMessage(Component.text("Вы в бою! Не выходите из игры, иначе умрёте.", NamedTextColor.RED));
        }
        f.until = System.currentTimeMillis() + duration();
        update(f);
    }

    private void update(Fight f) {
        long left = Math.max(0, f.until - System.currentTimeMillis());
        f.bar.name(Component.text("В бою: " + (left + 999) / 1000 + " сек. Не выходите!", NamedTextColor.RED));
        f.bar.progress(Math.max(0f, Math.min(1f, (float) left / duration())));
    }

    private void end(Player p) {
        Fight f = fights.remove(p.getUniqueId());
        if (f != null) p.hideBossBar(f.bar);
    }

    private void tick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            Fight f = fights.get(p.getUniqueId());
            if (f == null) continue;
            if (p.isInvulnerable()) {
                end(p); // например, игрока вызвали на проверку
            } else if (System.currentTimeMillis() >= f.until) {
                end(p);
                p.sendMessage(Component.text("Бой окончен, можно выходить.", NamedTextColor.GREEN));
            } else {
                update(f);
            }
        }
    }

    /** Источник урона учитывает стрелы, кристаллы и ТНТ: виновником считается игрок. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)
                || !(e.getDamageSource().getCausingEntity() instanceof Player attacker)
                || victim.equals(attacker)) return;
        tag(victim);
        tag(attacker);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) { end(e.getEntity()); }

    @EventHandler(priority = EventPriority.LOW)
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        if (!fights.containsKey(p.getUniqueId())) return;
        end(p);
        // Кик и выключение сервера не вина игрока
        if (Bukkit.isStopping() || e.getReason() == PlayerQuitEvent.QuitReason.KICKED || p.isDead()) return;
        p.setHealth(0);
        Bukkit.broadcast(Component.text(p.getName() + " вышел во время боя и погиб!", NamedTextColor.RED));
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlayerCommand(PlayerCommandPreprocessEvent e) {
        if (!fights.containsKey(e.getPlayer().getUniqueId())) return;
        String cmd = e.getMessage().substring(1).split(" ")[0].toLowerCase();
        cmd = cmd.substring(cmd.indexOf(':') + 1); // чтобы не обходили через /essentials:spawn
        if (!getConfig().getStringList("blocked-commands").contains(cmd)) return;
        e.setCancelled(true);
        e.getPlayer().sendMessage(Component.text("Эта команда недоступна во время боя.", NamedTextColor.RED));
    }
}
