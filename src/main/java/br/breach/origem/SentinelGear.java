package br.breach.origem;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemRarity;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Lança e Clava do Sentinela.
 * Botão direito = habilidade 1, Shift + botão direito = habilidade 2, tecla F = habilidade 3.
 * As armas só funcionam na mão principal.
 */
public final class SentinelGear implements Listener {
    private static final TextColor GOLD = TextColor.color(0xF3C87D);
    private static NamespacedKey spearKey;
    private static NamespacedKey clubKey;
    private static OrigemPlugin plugin;

    private final Map<String, Long> cd = new HashMap<>();
    private final Map<UUID, Long> reflectUntil = new HashMap<>();
    private final Map<UUID, Long> guardUntil = new HashMap<>();
    private final Map<UUID, Double> guardStored = new HashMap<>();
    private final List<BukkitTask> tasks = new ArrayList<>();
    private boolean reflecting = false;

    public SentinelGear(OrigemPlugin pl) {
        plugin = pl;
        spearKey = new NamespacedKey(pl, "sentinel_spear");
        clubKey = new NamespacedKey(pl, "sentinel_club");
    }

    // ------------------------------------------------------------------ itens

    private static Component line(String text, TextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    private static void attr(ItemMeta m, Attribute a, String id, double v) {
        m.addAttributeModifier(a, new AttributeModifier(new NamespacedKey(plugin, id), v,
                AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND));
    }

    public static ItemStack spear() {
        ItemStack item = new ItemStack(Material.BREEZE_ROD);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(line("Lança do Sentinela", GOLD).decoration(TextDecoration.BOLD, true));
        meta.lore(List.of(
                line("A arma de quem nunca recua.", NamedTextColor.GRAY),
                Component.empty(),
                line("Botão direito: Cravar (prende o alvo)", NamedTextColor.GOLD),
                line("Shift + botão direito: Soberania (contra-golpe)", NamedTextColor.GOLD),
                line("Tecla F: Chuva de Lanças", NamedTextColor.YELLOW)
        ));
        NamespacedKey model = NamespacedKey.fromString("breach:sentinel_spear");
        if (model != null) meta.setItemModel(model);
        attr(meta, Attribute.ATTACK_DAMAGE, "spear_dmg", plugin.getConfig().getDouble("sentinela.lanca.dano", 7.0));
        attr(meta, Attribute.ATTACK_SPEED, "spear_spd", -2.4);
        attr(meta, Attribute.ENTITY_INTERACTION_RANGE, "spear_rng", plugin.getConfig().getDouble("sentinela.lanca.alcance-extra", 1.5));
        meta.setMaxStackSize(1);
        meta.setRarity(ItemRarity.EPIC);
        meta.setEnchantmentGlintOverride(true);
        meta.getPersistentDataContainer().set(spearKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    /** visual = custom (padrão): a clava no formato da mace do Minecraft, só que preta e dourada (resource pack). visual = mace: a textura normal da mace. */
    private static boolean vanillaClub() {
        return !"custom".equalsIgnoreCase(plugin.getConfig().getString("sentinela.clava.visual", "custom"));
    }

    public static ItemStack club() {
        final boolean vanilla = vanillaClub();
        ItemStack item = new ItemStack(Material.MACE);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(line("Clava do Sentinela", GOLD).decoration(TextDecoration.BOLD, true));
        meta.lore(List.of(
                line("Pesada demais para quem não aguenta o peso.", NamedTextColor.GRAY),
                Component.empty(),
                line("Botão direito: Pancada Gravitacional", NamedTextColor.GOLD),
                line("Shift + botão direito: Adaptação (guarda e devolve)", NamedTextColor.GOLD),
                line("Tecla F: Buraco Negro", NamedTextColor.DARK_PURPLE)
        ));
        if (!vanilla) {
            NamespacedKey model = NamespacedKey.fromString("breach:sentinel_club");
            if (model != null) meta.setItemModel(model);
        }
        attr(meta, Attribute.ATTACK_DAMAGE, "club_dmg", plugin.getConfig().getDouble("sentinela.clava.dano", 10.0));
        attr(meta, Attribute.ATTACK_SPEED, "club_spd", -3.0);
        meta.setMaxStackSize(1);
        meta.setRarity(ItemRarity.EPIC);
        meta.setEnchantmentGlintOverride(true);
        meta.getPersistentDataContainer().set(clubKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    public static boolean isSpear(ItemStack item) {
        return item != null && item.getType() == Material.BREEZE_ROD && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(spearKey, PersistentDataType.BYTE);
    }

    public static boolean isClub(ItemStack item) {
        return item != null && (item.getType() == Material.BREEZE_ROD || item.getType() == Material.MACE) && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(clubKey, PersistentDataType.BYTE);
    }

    // ------------------------------------------------------------------ util

    private int cfgI(String path, int def) {
        return plugin.getConfig().getInt("sentinela." + path, def);
    }

    private double cfgD(String path, double def) {
        return plugin.getConfig().getDouble("sentinela." + path, def);
    }

    private boolean cooling(Player p, String key, String label) {
        long now = System.currentTimeMillis();
        Long until = cd.get(p.getUniqueId() + key);
        if (until != null && until > now) {
            p.sendActionBar(Component.text(label + " em recarga: " + ((until - now + 999) / 1000) + "s", NamedTextColor.RED));
            return true;
        }
        return false;
    }

    private void setCd(Player p, String key, int seconds) {
        cd.put(p.getUniqueId() + key, System.currentTimeMillis() + seconds * 1000L);
    }

    private static boolean targetable(Entity e, Player caster) {
        if (!(e instanceof LivingEntity) || e instanceof ArmorStand || e.equals(caster)) return false;
        if (e instanceof Player pl) {
            return pl.getGameMode() != GameMode.SPECTATOR && pl.getGameMode() != GameMode.CREATIVE;
        }
        return true;
    }

    private void run(BukkitRunnable r, long delay, long period) {
        tasks.add(r.runTaskTimer(plugin, delay, period));
    }

    private void later(Runnable r, long ticks) {
        tasks.add(Bukkit.getScheduler().runTaskLater(plugin, r, ticks));
    }

    private static void goldDust(World w, Location l, int count, double spread) {
        w.spawnParticle(Particle.DUST, l, count, spread, spread, spread, 0,
                new Particle.DustOptions(Color.fromRGB(0xF3C87D), 1.3f));
    }

    // ------------------------------------------------------------------ eventos

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        Action a = e.getAction();
        if (a != Action.RIGHT_CLICK_AIR && a != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack item = e.getItem();
        boolean spear = isSpear(item);
        boolean club = isClub(item);
        if (!spear && !club) return;
        e.setUseItemInHand(Event.Result.DENY);
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (spear) {
            if (p.isSneaking()) sovereignty(p); else pin(p);
        } else {
            if (p.isSneaking()) guardian(p); else gravitySlam(p);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        ItemStack main = e.getOffHandItem(); // o que estava na mão principal
        if (isSpear(main)) {
            e.setCancelled(true);
            spearRain(e.getPlayer());
        } else if (isClub(main)) {
            e.setCancelled(true);
            blackHole(e.getPlayer());
        }
    }

    /** Soberania (contra-golpe) e Adaptação (guarda que acumula dano). */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player v)) return;
        long now = System.currentTimeMillis();

        if (!reflecting && e instanceof EntityDamageByEntityEvent be) {
            Long r = reflectUntil.get(v.getUniqueId());
            if (r != null && r > now) {
                LivingEntity src = null;
                Entity d = be.getDamager();
                if (d instanceof LivingEntity le) {
                    src = le;
                } else if (d instanceof Projectile pr && pr.getShooter() instanceof LivingEntity le2) {
                    src = le2;
                }
                if (src != null && !src.equals(v)) {
                    counterStrike(v, src, e.getFinalDamage());
                    e.setCancelled(true);
                    return;
                }
            }
        }

        Long g = guardUntil.get(v.getUniqueId());
        if (g != null && g > now) {
            double absorbed = e.getDamage() * cfgD("clava.adaptacao-reducao", 0.5);
            e.setDamage(e.getDamage() - absorbed);
            guardStored.merge(v.getUniqueId(), absorbed, Double::sum);
            v.getWorld().spawnParticle(Particle.CRIT, v.getLocation().add(0, 1, 0), 8, 0.4, 0.6, 0.4, 0.2);
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        clear(e.getEntity());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        clear(e.getPlayer());
    }

    private void clear(Player p) {
        reflectUntil.remove(p.getUniqueId());
        guardUntil.remove(p.getUniqueId());
        guardStored.remove(p.getUniqueId());
        removeKb(p);
    }

    public void shutdown() {
        for (BukkitTask t : tasks) t.cancel();
        tasks.clear();
        for (Player p : Bukkit.getOnlinePlayers()) removeKb(p);
    }

    private void removeKb(Player p) {
        AttributeInstance kb = p.getAttribute(Attribute.KNOCKBACK_RESISTANCE);
        if (kb != null) kb.removeModifier(new NamespacedKey(plugin, "guard_kb"));
    }

    // ------------------------------------------------------------------ lança

    /**
     * Habilidade 1, Cravar: a lança vira um raio dourado de 30 blocos. Quem for atingido
     * leva dano e fica CRAVADO no chão (não anda nem pula) por alguns segundos e brilhando.
     * Se errar, a recarga cai para só 3 segundos.
     */
    private void pin(Player p) {
        if (cooling(p, "pin", "Cravar")) return;
        final World w = p.getWorld();
        Location eye = p.getEyeLocation();
        Vector dir = eye.getDirection();
        double range = cfgD("lanca.cravar-alcance", 30.0);
        RayTraceResult rr = w.rayTrace(eye, dir, range, FluidCollisionMode.NEVER, true, 0.6,
                en -> targetable(en, p));
        double len = range;
        LivingEntity hit = null;
        if (rr != null) {
            len = rr.getHitPosition().distance(eye.toVector());
            if (rr.getHitEntity() instanceof LivingEntity le) hit = le;
        }
        w.playSound(p.getLocation(), Sound.ITEM_TRIDENT_THROW, SoundCategory.PLAYERS, 1.5f, 0.7f);
        for (double d = 1.2; d < len; d += 0.6) {
            Location l = eye.clone().add(dir.clone().multiply(d));
            goldDust(w, l, 2, 0.04);
            w.spawnParticle(Particle.END_ROD, l, 1, 0, 0, 0, 0);
        }
        if (hit == null) {
            setCd(p, "pin", 3);
            return;
        }
        setCd(p, "pin", cfgI("lanca.cravar-cooldown", 10));
        final LivingEntity target = hit;
        final int ticks = cfgI("lanca.cravar-segundos", 2) * 20;
        target.damage(cfgD("lanca.cravar-dano", 8.0), p);
        target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, ticks, 9, false, false, true));
        target.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, ticks, 128, false, false, false));
        target.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, ticks + 40, 0, false, false, false));
        Location tl = target.getLocation();
        w.playSound(tl, Sound.ITEM_TRIDENT_HIT_GROUND, SoundCategory.PLAYERS, 2f, 0.6f);
        w.playSound(tl, Sound.BLOCK_ANVIL_LAND, SoundCategory.PLAYERS, 1.2f, 1.6f);
        w.spawnParticle(Particle.EXPLOSION, tl.clone().add(0, 1, 0), 1);
        // lança dourada fincada no chão sobre o alvo (efeito visual)
        run(new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                t += 2;
                if (t > ticks || !target.isValid()) {
                    cancel();
                    return;
                }
                Location b = target.getLocation();
                for (double y = 0; y < 3.5; y += 0.35) {
                    goldDust(w, b.clone().add(0, y, 0), 1, 0.03);
                }
                for (int i = 0; i < 8; i++) {
                    double ang = i * Math.PI / 4 + t * 0.2;
                    goldDust(w, b.clone().add(Math.cos(ang) * 1.0, 0.1, Math.sin(ang) * 1.0), 1, 0.02);
                }
            }
        }, 0L, 2L);
    }

    /**
     * Habilidade 2, Soberania: por poucos segundos, o primeiro ataque que você recebe é anulado,
     * volta para quem atacou com 150% do dano e você aparece atrás dele.
     */
    private void sovereignty(Player p) {
        if (cooling(p, "sov", "Soberania")) return;
        setCd(p, "sov", cfgI("lanca.soberania-cooldown", 35));
        final int secs = cfgI("lanca.soberania-segundos", 4);
        reflectUntil.put(p.getUniqueId(), System.currentTimeMillis() + secs * 1000L);
        final World w = p.getWorld();
        w.playSound(p.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, SoundCategory.PLAYERS, 1.5f, 1.4f);
        p.sendActionBar(Component.text("SOBERANIA: o próximo ataque será devolvido", GOLD));
        run(new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                t++;
                Long until = reflectUntil.get(p.getUniqueId());
                if (!p.isOnline() || until == null || until <= System.currentTimeMillis()) {
                    cancel();
                    return;
                }
                Location c = p.getLocation();
                for (int i = 0; i < 12; i++) {
                    double ang = (t * 0.3) + i * Math.PI / 6;
                    goldDust(w, c.clone().add(Math.cos(ang) * 1.1, 1.0 + Math.sin(t * 0.2 + i) * 0.5, Math.sin(ang) * 1.1), 1, 0);
                }
            }
        }, 0L, 2L);
    }

    private void counterStrike(Player v, LivingEntity src, double damage) {
        reflectUntil.remove(v.getUniqueId()); // vale para um golpe só
        World w = v.getWorld();
        w.playSound(v.getLocation(), Sound.ITEM_SHIELD_BLOCK, SoundCategory.PLAYERS, 1.5f, 0.7f);
        w.spawnParticle(Particle.END_ROD, v.getLocation().add(0, 1, 0), 30, 0.5, 0.7, 0.5, 0.1);

        // aparece atrás de quem atacou, se o espaço estiver livre
        Location sl = src.getLocation();
        Vector back = sl.getDirection().setY(0);
        if (back.lengthSquared() > 0.0001) {
            back.normalize().multiply(-1.6);
            Location dest = sl.clone().add(back);
            if (dest.getBlock().isPassable() && dest.clone().add(0, 1, 0).getBlock().isPassable()) {
                dest.setDirection(sl.toVector().subtract(dest.toVector()));
                v.teleport(dest);
                w.spawnParticle(Particle.REVERSE_PORTAL, dest.clone().add(0, 1, 0), 30, 0.4, 0.6, 0.4, 0.1);
            }
        }
        reflecting = true;
        try {
            src.damage(damage * cfgD("lanca.soberania-multiplicador", 1.5), v);
        } finally {
            reflecting = false;
        }
        w.spawnParticle(Particle.SWEEP_ATTACK, src.getLocation().add(0, 1, 0), 3, 0.3, 0.3, 0.3, 0);
        w.spawnParticle(Particle.ELECTRIC_SPARK, src.getLocation().add(0, 1, 0), 30, 0.4, 0.6, 0.4, 0.3);
        w.playSound(src.getLocation(), Sound.ENTITY_PLAYER_ATTACK_CRIT, SoundCategory.PLAYERS, 1.5f, 0.8f);
    }

    /** Habilidade 3, Chuva de Lanças: após uma pequena preparação, lanças douradas caem do céu na área marcada. */
    private void spearRain(Player p) {
        if (cooling(p, "rain", "Chuva de Lanças")) return;
        setCd(p, "rain", cfgI("lanca.chuva-cooldown", 50));
        final World w = p.getWorld();
        Location eye = p.getEyeLocation();
        RayTraceResult rr = w.rayTraceBlocks(eye, eye.getDirection(), 25);
        final Location center = rr != null
                ? rr.getHitPosition().toLocation(w)
                : eye.clone().add(eye.getDirection().multiply(14));
        final double radius = cfgD("lanca.chuva-raio", 9.0);
        final int dur = cfgI("lanca.chuva-segundos", 6) * 20;
        final double dmg = cfgD("lanca.chuva-dano", 5.0);
        w.playSound(center, Sound.BLOCK_BEACON_POWER_SELECT, SoundCategory.PLAYERS, 3f, 1.2f);
        p.sendActionBar(Component.text("CHUVA DE LANÇAS", GOLD));
        run(new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                t++;
                if (!p.isOnline() || t > 20 + dur) {
                    cancel();
                    return;
                }
                // anel marcando a área
                for (int i = 0; i < 24; i++) {
                    double ang = i * Math.PI / 12 + t * 0.05;
                    goldDust(w, center.clone().add(Math.cos(ang) * radius, 0.15, Math.sin(ang) * radius), 1, 0);
                }
                if (t <= 20 || t % 2 != 0) return;
                for (int k = 0; k < 2; k++) {
                    double ang = Math.random() * Math.PI * 2;
                    double rad = Math.sqrt(Math.random()) * radius;
                    double x = center.getX() + Math.cos(ang) * rad;
                    double z = center.getZ() + Math.sin(ang) * rad;
                    Location top = new Location(w, x, center.getY() + 8, z);
                    RayTraceResult g = w.rayTraceBlocks(top, new Vector(0, -1, 0), 24);
                    double gy = g != null ? g.getHitPosition().getY() : center.getY();
                    Location impact = new Location(w, x, gy, z);
                    for (double y = 0; y < 22; y += 1.1) {
                        goldDust(w, impact.clone().add(0, y, 0), 1, 0.02);
                        if (y % 2.2 < 1.1) w.spawnParticle(Particle.END_ROD, impact.clone().add(0, y, 0), 1, 0, 0, 0, 0);
                    }
                    w.spawnParticle(Particle.CRIT, impact.clone().add(0, 0.2, 0), 14, 0.3, 0.2, 0.3, 0.3);
                    w.spawnParticle(Particle.FLASH, impact.clone().add(0, 0.3, 0), 1);
                    w.playSound(impact, Sound.ITEM_TRIDENT_HIT_GROUND, SoundCategory.PLAYERS, 1.4f, 1.2f);
                    for (Entity en : w.getNearbyEntities(impact, 2.2, 3, 2.2)) {
                        if (!targetable(en, p)) continue;
                        LivingEntity le = (LivingEntity) en;
                        le.damage(dmg, p);
                        le.setVelocity(le.getVelocity().add(new Vector(0, 0.35, 0)));
                    }
                }
            }
        }, 0L, 1L);
    }

    // ------------------------------------------------------------------ clava

    /** Habilidade 1, Pancada Gravitacional: puxa todo mundo para perto e então esmaga o chão. */
    private void gravitySlam(Player p) {
        if (cooling(p, "grav", "Pancada Gravitacional")) return;
        setCd(p, "grav", cfgI("clava.pancada-cooldown", 14));
        final World w = p.getWorld();
        final double radius = cfgD("clava.pancada-raio", 8.0);
        final double dmg = cfgD("clava.pancada-dano", 7.0);
        w.playSound(p.getLocation(), Sound.BLOCK_END_PORTAL_FRAME_FILL, SoundCategory.PLAYERS, 2f, 0.5f);
        run(new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                t += 2;
                if (!p.isOnline() || p.isDead()) {
                    cancel();
                    return;
                }
                Location c = p.getLocation().add(0, 1, 0);
                if (t <= 10) {
                    // fase 1: puxão
                    for (int i = 0; i < 16; i++) {
                        double ang = i * Math.PI / 8 + t * 0.4;
                        double rad = radius * (1.0 - t / 12.0);
                        w.spawnParticle(Particle.REVERSE_PORTAL, c.clone().add(Math.cos(ang) * rad, -0.8, Math.sin(ang) * rad), 1, 0, 0, 0, 0);
                    }
                    for (Entity en : p.getNearbyEntities(radius, radius, radius)) {
                        if (!targetable(en, p)) continue;
                        Vector pull = p.getLocation().toVector().subtract(en.getLocation().toVector()).setY(0);
                        if (pull.lengthSquared() < 2.25) continue;
                        en.setVelocity(pull.normalize().multiply(0.9).setY(0.1));
                    }
                    return;
                }
                // fase 2: pancada
                cancel();
                Location base = p.getLocation();
                w.playSound(base, Sound.ENTITY_GENERIC_EXPLODE, SoundCategory.PLAYERS, 2.5f, 0.6f);
                w.playSound(base, Sound.BLOCK_ANVIL_LAND, SoundCategory.PLAYERS, 2f, 0.5f);
                w.spawnParticle(Particle.EXPLOSION, base, 1);
                for (int ring = 1; ring <= 6; ring++) {
                    final int r = ring;
                    later(() -> {
                        for (int i = 0; i < 28; i++) {
                            double ang = i * Math.PI / 14;
                            Location l = base.clone().add(Math.cos(ang) * r, 0.2, Math.sin(ang) * r);
                            w.spawnParticle(Particle.BLOCK, l, 5, 0.2, 0.1, 0.2, 0, Material.DEEPSLATE.createBlockData());
                            goldDust(w, l.clone().add(0, 0.3, 0), 1, 0);
                        }
                    }, ring * 2L);
                }
                for (Entity en : p.getNearbyEntities(6, 4, 6)) {
                    if (!targetable(en, p)) continue;
                    LivingEntity le = (LivingEntity) en;
                    le.damage(dmg, p);
                    le.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 3, false, true, true));
                    Vector away = le.getLocation().toVector().subtract(base.toVector()).setY(0);
                    if (away.lengthSquared() < 0.0001) away = new Vector(0, 0, 1);
                    le.setVelocity(away.normalize().multiply(0.5).setY(0.7));
                }
            }
        }, 0L, 2L);
    }

    /**
     * Habilidade 2, Adaptação: durante alguns segundos você sofre metade do dano e fica imóvel.
     * Todo dano que você deixou de sofrer fica guardado e é liberado numa onda no final.
     */
    private void guardian(Player p) {
        if (cooling(p, "guard", "Adaptação")) return;
        setCd(p, "guard", cfgI("clava.adaptacao-cooldown", 40));
        final int secs = cfgI("clava.adaptacao-segundos", 6);
        guardUntil.put(p.getUniqueId(), System.currentTimeMillis() + secs * 1000L);
        guardStored.put(p.getUniqueId(), 0.0);
        AttributeInstance kb = p.getAttribute(Attribute.KNOCKBACK_RESISTANCE);
        if (kb != null) {
            NamespacedKey key = new NamespacedKey(plugin, "guard_kb");
            kb.removeModifier(key);
            kb.addModifier(new AttributeModifier(key, 1.0, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.ANY));
        }
        final World w = p.getWorld();
        w.playSound(p.getLocation(), Sound.ITEM_SHIELD_BLOCK, SoundCategory.PLAYERS, 2f, 0.5f);
        w.playSound(p.getLocation(), Sound.BLOCK_ANVIL_USE, SoundCategory.PLAYERS, 1.2f, 0.7f);
        p.sendActionBar(Component.text("ADAPTAÇÃO: guardando o dano...", GOLD));
        run(new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                t += 2;
                Long until = guardUntil.get(p.getUniqueId());
                if (!p.isOnline() || until == null) {
                    cancel();
                    return;
                }
                double stored = guardStored.getOrDefault(p.getUniqueId(), 0.0);
                Location c = p.getLocation();
                for (int i = 0; i < 10; i++) {
                    double ang = t * 0.35 + i * Math.PI / 5;
                    double h = (i % 5) * 0.45;
                    goldDust(w, c.clone().add(Math.cos(ang) * 1.0, h, Math.sin(ang) * 1.0), 1, 0);
                }
                p.sendActionBar(Component.text("ADAPTAÇÃO  |  dano guardado: " + String.format("%.1f", stored), GOLD));
                if (until <= System.currentTimeMillis()) {
                    cancel();
                    release(p);
                }
            }
        }, 0L, 2L);
    }

    private void release(Player p) {
        double stored = Math.min(guardStored.getOrDefault(p.getUniqueId(), 0.0), cfgD("clava.adaptacao-max-dano", 24.0));
        guardUntil.remove(p.getUniqueId());
        guardStored.remove(p.getUniqueId());
        removeKb(p);
        World w = p.getWorld();
        Location base = p.getLocation();
        w.playSound(base, Sound.ENTITY_GENERIC_EXPLODE, SoundCategory.PLAYERS, 2f, 0.7f);
        w.spawnParticle(Particle.EXPLOSION, base.clone().add(0, 1, 0), 1);
        for (int ring = 1; ring <= 6; ring++) {
            final int r = ring;
            later(() -> {
                for (int i = 0; i < 28; i++) {
                    double ang = i * Math.PI / 14;
                    goldDust(w, base.clone().add(Math.cos(ang) * r, 0.3, Math.sin(ang) * r), 2, 0.05);
                }
            }, ring * 2L);
        }
        if (stored < 1.0) return;
        for (Entity en : p.getNearbyEntities(6, 3, 6)) {
            if (!targetable(en, p)) continue;
            LivingEntity le = (LivingEntity) en;
            le.damage(stored, p);
            Vector away = le.getLocation().toVector().subtract(base.toVector()).setY(0);
            if (away.lengthSquared() < 0.0001) away = new Vector(0, 0, 1);
            le.setVelocity(away.normalize().multiply(0.9).setY(0.5));
        }
    }

    /** Habilidade 3, Buraco Negro: puxa tudo para onde você olha e causa dano ignorando armadura. */
    private void blackHole(Player p) {
        if (cooling(p, "hole", "Buraco Negro")) return;
        setCd(p, "hole", cfgI("clava.buraco-cooldown", 60));
        final World w = p.getWorld();
        Location eye = p.getEyeLocation();
        RayTraceResult rr = w.rayTraceBlocks(eye, eye.getDirection(), 25);
        final Location center = rr != null
                ? rr.getHitPosition().toLocation(w).add(0, 1.2, 0)
                : eye.clone().add(eye.getDirection().multiply(12));
        final double radius = cfgD("clava.buraco-raio", 10.0);
        final int ticks = cfgI("clava.buraco-duracao", 20) * 20;
        final double dps = cfgD("clava.buraco-dano-por-segundo", 2.0);
        w.playSound(center, Sound.BLOCK_END_PORTAL_SPAWN, SoundCategory.PLAYERS, 3f, 0.6f);
        run(new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                t++;
                if (t > ticks || !p.isOnline()) {
                    w.playSound(center, Sound.ENTITY_GENERIC_EXPLODE, SoundCategory.PLAYERS, 2f, 0.5f);
                    cancel();
                    return;
                }
                w.spawnParticle(Particle.REVERSE_PORTAL, center, 40, 1.2, 1.2, 1.2, 0.2);
                w.spawnParticle(Particle.SMOKE, center, 10, 0.6, 0.6, 0.6, 0.02);
                for (int i = 0; i < 6; i++) {
                    double ang = t * 0.35 + i * Math.PI / 3;
                    double rad = 2.5 + Math.sin(t * 0.1 + i);
                    w.spawnParticle(Particle.DUST, center.clone().add(Math.cos(ang) * rad, Math.sin(t * 0.2 + i) * 0.8, Math.sin(ang) * rad),
                            1, 0, 0, 0, 0, new Particle.DustOptions(Color.fromRGB(0x1B1426), 1.6f));
                    goldDust(w, center.clone().add(Math.cos(ang + 1) * (rad + 0.7), Math.cos(t * 0.2 + i) * 0.8, Math.sin(ang + 1) * (rad + 0.7)), 1, 0);
                }
                boolean tick = t % 20 == 0;
                for (Entity en : w.getNearbyEntities(center, radius, radius, radius)) {
                    if (en.equals(p) || en instanceof ArmorStand) continue;
                    if (en instanceof Player pl && (pl.getGameMode() == GameMode.SPECTATOR || pl.getGameMode() == GameMode.CREATIVE)) continue;
                    Vector pull = center.toVector().subtract(en.getLocation().toVector().add(new Vector(0, 1, 0)));
                    double dist = pull.length();
                    if (dist > radius) continue;
                    if (dist > 1.2) {
                        en.setVelocity(pull.normalize().multiply(Math.min(0.55, 0.15 + dist * 0.05)));
                    } else {
                        en.setVelocity(new Vector(0, 0.05, 0));
                    }
                    if (tick && en instanceof LivingEntity le) {
                        le.setHealth(Math.max(0.0, le.getHealth() - dps));
                        le.playHurtAnimation(0f);
                    }
                }
            }
        }, 0L, 1L);
    }
}
