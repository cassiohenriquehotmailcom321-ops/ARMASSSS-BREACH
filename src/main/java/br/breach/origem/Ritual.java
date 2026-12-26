package br.breach.origem;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Skull;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import com.destroystokyo.paper.profile.PlayerProfile;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Ritual de criação: quando as cabeças de TODOS os participantes (os donos dos
 * fragmentos, lista fragment-owners) estão colocadas perto uma da outra, cai um
 * raio e o Coração Primordial aparece.
 */
public final class Ritual implements Listener {
    private final OrigemPlugin plugin;
    private boolean running = false;

    public Ritual(OrigemPlugin plugin) {
        this.plugin = plugin;
    }

    /** Nicks (originais) dos participantes. */
    private List<String> participants() {
        List<String> out = new ArrayList<>();
        ConfigurationSection sec = plugin.getConfig().getConfigurationSection("fragment-owners");
        if (sec != null) {
            out.addAll(sec.getKeys(false));
        } else {
            out.addAll(Collapse.defaultOwners().keySet());
        }
        return out;
    }

    /** Cabeça de um participante (para o comando /origem heads). */
    public static ItemStack head(String nick) {
        ItemStack item = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) item.getItemMeta();
        PlayerProfile profile = Bukkit.createProfile(nick);
        meta.setPlayerProfile(profile);
        meta.displayName(Component.text("Cabeça de " + nick, NamedTextColor.GOLD)
                .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
        item.setItemMeta(meta);
        return item;
    }

    public List<ItemStack> allHeads() {
        List<ItemStack> list = new ArrayList<>();
        for (String nick : participants()) list.add(head(nick));
        return list;
    }

    private static String nameOf(Skull skull) {
        String name = null;
        try {
            org.bukkit.profile.PlayerProfile pp = skull.getPlayerProfile();
            if (pp != null) name = pp.getName();
        } catch (Throwable ignored) {
            // API antiga: cai para o fallback abaixo
        }
        if (name == null && skull.getOwningPlayer() != null) {
            name = skull.getOwningPlayer().getName();
        }
        return name;
    }

    private static boolean isHead(Material m) {
        return m == Material.PLAYER_HEAD || m == Material.PLAYER_WALL_HEAD;
    }

    /** Procura as cabeças dos participantes ao redor. Retorna null se faltar alguma. */
    private Map<String, Block> findHeads(Location center) {
        int r = plugin.getConfig().getInt("ritual.radius", 8);
        Set<String> required = new HashSet<>();
        for (String n : participants()) required.add(Collapse.norm(n));

        Map<String, Block> found = new HashMap<>();
        World w = center.getWorld();
        int cx = center.getBlockX(), cy = center.getBlockY(), cz = center.getBlockZ();
        for (int x = cx - r; x <= cx + r; x++) {
            for (int y = cy - r; y <= cy + r; y++) {
                for (int z = cz - r; z <= cz + r; z++) {
                    Block b = w.getBlockAt(x, y, z);
                    if (!isHead(b.getType())) continue;
                    BlockState st = b.getState();
                    if (!(st instanceof Skull skull)) continue;
                    String name = nameOf(skull);
                    if (name == null) continue;
                    String key = Collapse.norm(name);
                    if (required.contains(key)) found.putIfAbsent(key, b);
                }
            }
        }
        return found.keySet().containsAll(required) ? found : null;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (!plugin.getConfig().getBoolean("ritual.enabled", true)) return;
        if (!isHead(e.getBlockPlaced().getType())) return;
        final Location at = e.getBlockPlaced().getLocation();
        final Player placer = e.getPlayer();
        // 1 tick depois, para o estado da cabeça já estar gravado no bloco
        Bukkit.getScheduler().runTask(plugin, () -> tryStart(at, placer));
    }

    private void tryStart(Location at, Player placer) {
        if (running) return;
        Map<String, Block> heads = findHeads(at);
        if (heads == null) return;
        running = true;

        // centro = média das posições das cabeças
        double sx = 0, sy = 0, sz = 0;
        for (Block b : heads.values()) {
            sx += b.getX() + 0.5;
            sy += b.getY();
            sz += b.getZ() + 0.5;
        }
        int n = heads.size();
        final Location center = new Location(at.getWorld(), sx / n, sy / n, sz / n);
        final World w = center.getWorld();

        Bukkit.getServer().showTitle(Title.title(
                Component.text("AS CABEÇAS SE UNIRAM", NamedTextColor.DARK_RED),
                Component.text("Algo está despertando...", NamedTextColor.GRAY),
                Title.Times.times(java.time.Duration.ofMillis(300), java.time.Duration.ofSeconds(3), java.time.Duration.ofMillis(600))));
        w.playSound(center, Sound.ENTITY_WITHER_SPAWN, SoundCategory.MASTER, 2f, 0.5f);

        // crescendo de faíscas durante 3 segundos
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                t++;
                for (Block b : heads.values()) {
                    Location l = b.getLocation().add(0.5, 0.6, 0.5);
                    w.spawnParticle(Particle.ELECTRIC_SPARK, l, 6, 0.25, 0.4, 0.25, 0.05);
                    w.spawnParticle(Particle.DUST, l, 4, 0.2, 0.3, 0.2, 0,
                            new Particle.DustOptions(Color.fromRGB(0xE02030), 1.4f));
                }
                if (t % 10 == 0) {
                    w.playSound(center, Sound.BLOCK_BEACON_AMBIENT, SoundCategory.MASTER, 3f, 0.5f + t / 60f);
                }
                if (t >= 60) {
                    cancel();
                    strike(center, heads, placer);
                }
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    private void strike(Location center, Map<String, Block> heads, Player placer) {
        World w = center.getWorld();
        // se alguém quebrou uma cabeça durante a contagem, cancela
        for (Block b : heads.values()) {
            if (!isHead(b.getType())) {
                Bukkit.getServer().sendMessage(Component.text("O ritual foi interrompido.", NamedTextColor.GRAY));
                running = false;
                return;
            }
        }

        boolean remove = plugin.getConfig().getBoolean("ritual.remove-heads", true);
        if (remove) {
            for (Block b : heads.values()) {
                w.spawnParticle(Particle.EXPLOSION, b.getLocation().add(0.5, 0.5, 0.5), 1);
                b.setType(Material.AIR);
            }
        }

        // raio só visual (não causa dano nem fogo) + som de trovão
        w.strikeLightningEffect(center);
        w.playSound(center, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, SoundCategory.MASTER, 6f, 1f);
        w.playSound(center, Sound.ENTITY_GENERIC_EXPLODE, SoundCategory.MASTER, 3f, 0.6f);
        w.spawnParticle(Particle.EXPLOSION_EMITTER, center, 1);
        w.spawnParticle(Particle.END_ROD, center.clone().add(0, 1, 0), 120, 1.2, 1.2, 1.2, 0.15);

        final Location spawn = center.clone().add(0, 1.4, 0);
        final boolean give = "give".equalsIgnoreCase(plugin.getConfig().getString("ritual.heart-mode", "drop"));
        if (give && placer != null && placer.isOnline()) {
            placer.getInventory().addItem(Items.heart()).values()
                    .forEach(left -> w.dropItemNaturally(placer.getLocation(), left));
            placer.sendMessage(Component.text("O Coração Primordial é seu.", NamedTextColor.RED));
        } else {
            Item item = w.dropItem(spawn, Items.heart());
            item.setUnlimitedLifetime(true);
            item.setGravity(false);
            item.setVelocity(new org.bukkit.util.Vector(0, 0, 0));
            item.setInvulnerable(true);
            item.setGlowing(true);
            item.setPickupDelay(60);
            // fica flutuando com brilho vermelho até alguém pegar
            new BukkitRunnable() {
                @Override
                public void run() {
                    if (!item.isValid()) {
                        cancel();
                        return;
                    }
                    Location l = item.getLocation().add(0, 0.3, 0);
                    w.spawnParticle(Particle.DUST, l, 5, 0.3, 0.3, 0.3, 0,
                            new Particle.DustOptions(Color.fromRGB(0xE02030), 1.3f));
                    w.spawnParticle(Particle.END_ROD, l, 1, 0.3, 0.3, 0.3, 0.01);
                }
            }.runTaskTimer(plugin, 0L, 4L);
        }

        Bukkit.getServer().showTitle(Title.title(
                Component.text("CORAÇÃO PRIMORDIAL", NamedTextColor.RED),
                Component.text("A origem de todas as relíquias", NamedTextColor.GOLD),
                Title.Times.times(java.time.Duration.ofMillis(200), java.time.Duration.ofSeconds(4), java.time.Duration.ofSeconds(1))));
        running = false;
    }
}
