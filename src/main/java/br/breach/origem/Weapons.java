package br.breach.origem;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemRarity;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import com.destroystokyo.paper.profile.PlayerProfile;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * Armas dos poderes da Breach: Fantasma, Camaleão, Corvo, Zombie, Vampiro, Paradoxo e Espectro.
 * Botão direito = habilidade 1, Shift + botão direito = habilidade 2, tecla F = habilidade 3.
 * (A Lança e a Clava do Sentinela ficam na classe SentinelGear.)
 */
public final class Weapons implements Listener {

    // ------------------------------------------------------------------ estrutura

    /** Contexto de uso: scale 1.0 = força total; cópias do Camaleão rodam com 0.8. */
    static final class Cast {
        final Player p;
        final double s;

        Cast(Player p, double s) {
            this.p = p;
            this.s = s;
        }

        double d(double v) {
            return v * s;
        }

        int t(int ticks) {
            return Math.max(1, (int) Math.round(ticks * s));
        }
    }

    static final class Ability {
        final String id;
        final String name;
        final int cooldown;
        final Function<Cast, Boolean> body;

        Ability(String id, String name, int cooldown, Function<Cast, Boolean> body) {
            this.id = id;
            this.name = name;
            this.cooldown = cooldown;
            this.body = body;
        }
    }

    static final class Def {
        final String id;
        final String name;
        final String power;
        final Material base;
        final int rgb;
        final double dmg;
        final double speed;
        Ability[] ab = new Ability[3];

        Def(String id, String name, String power, Material base, int rgb, double dmg, double speed) {
            this.id = id;
            this.name = name;
            this.power = power;
            this.base = base;
            this.rgb = rgb;
            this.dmg = dmg;
            this.speed = speed;
        }
    }

    private static final class Use {
        final Ability ab;
        final long at;

        Use(Ability ab, long at) {
            this.ab = ab;
            this.at = at;
        }
    }

    private static final class Snap {
        final Location loc;
        final double health;

        Snap(Location loc, double health) {
            this.loc = loc;
            this.health = health;
        }
    }

    private final OrigemPlugin plugin;
    private final NamespacedKey weaponKey;
    private final Map<String, Def> defs = new LinkedHashMap<>();
    private final Map<String, Ability> abilities = new HashMap<>();

    private final Map<String, Long> cd = new HashMap<>();
    private final Map<UUID, Use> lastUse = new HashMap<>();
    private final Map<UUID, Long> silenced = new HashMap<>();
    private final Map<UUID, Long> possessed = new HashMap<>();
    private final Set<UUID> secondChance = new HashSet<>();
    private final Map<UUID, UUID> pactTarget = new HashMap<>();
    private final Map<UUID, Long> pactUntil = new HashMap<>();
    private final Map<UUID, UUID> hordeOwner = new HashMap<>();
    private final Map<UUID, GameMode> ghostRestore = new HashMap<>();
    private final Map<UUID, Deque<Snap>> history = new HashMap<>();
    private final Map<UUID, List<Ability>> copies = new HashMap<>();
    private final Map<UUID, UUID> disguiseTarget = new HashMap<>();
    private final Map<UUID, Long> disguiseUntil = new HashMap<>();
    private final Map<UUID, PlayerProfile> disguiseOriginal = new HashMap<>();
    private final List<BukkitTask> tasks = new ArrayList<>();

    public Weapons(OrigemPlugin plugin) {
        this.plugin = plugin;
        this.weaponKey = new NamespacedKey(plugin, "weapon");
        build();
        // histórico de posição/vida a cada segundo (usado pelo Rebobinar do Paradoxo)
        tasks.add(new BukkitRunnable() {
            @Override
            public void run() {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    Deque<Snap> q = history.computeIfAbsent(p.getUniqueId(), k -> new ArrayDeque<>());
                    q.addLast(new Snap(p.getLocation().clone(), p.getHealth()));
                    while (q.size() > 6) q.removeFirst();
                }
            }
        }.runTaskTimer(plugin, 20L, 20L));
    }

    public List<String> ids() {
        return new ArrayList<>(defs.keySet());
    }

    public void shutdown() {
        for (BukkitTask t : tasks) t.cancel();
        tasks.clear();
        for (UUID z : new ArrayList<>(hordeOwner.keySet())) {
            Entity en = Bukkit.getEntity(z);
            if (en != null) en.remove();
        }
        hordeOwner.clear();
        for (Player p : Bukkit.getOnlinePlayers()) {
            restoreGhost(p);
            endDisguise(p);
            p.setInvulnerable(false);
        }
    }

    // ------------------------------------------------------------------ itens

    private static Component line(String text, TextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    public ItemStack create(String id) {
        Def d = defs.get(id);
        if (d == null) return null;
        ItemStack item = new ItemStack(d.base);
        ItemMeta meta = item.getItemMeta();
        TextColor tc = TextColor.color(d.rgb);
        meta.displayName(line(d.name, tc).decoration(TextDecoration.BOLD, true));
        meta.lore(List.of(
                line("Poder " + d.power, NamedTextColor.GRAY),
                Component.empty(),
                line("Botão direito: " + d.ab[0].name, NamedTextColor.GOLD),
                line("Shift + botão direito: " + d.ab[1].name, NamedTextColor.GOLD),
                line("Tecla F: " + d.ab[2].name, NamedTextColor.RED)
        ));
        NamespacedKey model = NamespacedKey.fromString("breach:weapon_" + d.id);
        if (model != null) meta.setItemModel(model);
        meta.addAttributeModifier(Attribute.ATTACK_DAMAGE, new AttributeModifier(new NamespacedKey(plugin, "w_dmg_" + d.id),
                d.dmg, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND));
        meta.addAttributeModifier(Attribute.ATTACK_SPEED, new AttributeModifier(new NamespacedKey(plugin, "w_spd_" + d.id),
                d.speed, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND));
        meta.setUnbreakable(true);
        meta.addItemFlags(ItemFlag.HIDE_UNBREAKABLE);
        meta.setMaxStackSize(1);
        meta.setRarity(ItemRarity.EPIC);
        meta.setEnchantmentGlintOverride(true);
        meta.getPersistentDataContainer().set(weaponKey, PersistentDataType.STRING, d.id);
        item.setItemMeta(meta);
        return item;
    }

    private Def defOf(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        String id = item.getItemMeta().getPersistentDataContainer().get(weaponKey, PersistentDataType.STRING);
        return id == null ? null : defs.get(id);
    }

    // ------------------------------------------------------------------ utilidades

    private boolean targetable(Entity e, Player caster) {
        if (!(e instanceof LivingEntity) || e instanceof org.bukkit.entity.ArmorStand || e.equals(caster)) return false;
        if (caster.getUniqueId().equals(hordeOwner.get(e.getUniqueId()))) return false;
        if (e instanceof Player pl) {
            return pl.getGameMode() != GameMode.SPECTATOR && pl.getGameMode() != GameMode.CREATIVE;
        }
        return true;
    }

    private LivingEntity look(Player p, double range) {
        Location eye = p.getEyeLocation();
        RayTraceResult rr = p.getWorld().rayTraceEntities(eye, eye.getDirection(), range, 0.6, en -> targetable(en, p));
        if (rr != null && rr.getHitEntity() instanceof LivingEntity le) return le;
        return null;
    }

    private void run(BukkitRunnable r, long delay, long period) {
        tasks.add(r.runTaskTimer(plugin, delay, period));
    }

    private void later(Runnable r, long ticks) {
        tasks.add(Bukkit.getScheduler().runTaskLater(plugin, r, ticks));
    }

    private static void dust(World w, Location l, int count, double spread, int rgb, float size) {
        w.spawnParticle(Particle.DUST, l, count, spread, spread, spread, 0,
                new Particle.DustOptions(Color.fromRGB(rgb), size));
    }

    private static void say(Player p, String msg, int rgb) {
        p.sendActionBar(Component.text(msg, TextColor.color(rgb)));
    }

    private boolean isSilenced(Player p) {
        Long u = silenced.get(p.getUniqueId());
        return u != null && u > System.currentTimeMillis();
    }

    private static void trueDamage(LivingEntity le, double amount) {
        le.setHealth(Math.max(0.0, le.getHealth() - amount));
        le.playHurtAnimation(0f);
    }

    private static void heal(Player p, double amount) {
        double max = p.getAttribute(Attribute.MAX_HEALTH) != null ? p.getAttribute(Attribute.MAX_HEALTH).getValue() : 20.0;
        p.setHealth(Math.min(max, p.getHealth() + amount));
    }

    private static void freeze(LivingEntity le, int ticks) {
        le.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, ticks, 9, false, false, true));
        le.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, ticks, 128, false, false, false));
    }

    // ------------------------------------------------------------------ despacho

    private boolean cooling(Player p, String key, String label) {
        long now = System.currentTimeMillis();
        Long until = cd.get(p.getUniqueId() + key);
        if (until != null && until > now) {
            say(p, label + " em recarga: " + ((until - now + 999) / 1000) + "s", 0xFF5555);
            return true;
        }
        return false;
    }

    private void setCd(Player p, String key, int seconds) {
        cd.put(p.getUniqueId() + key, System.currentTimeMillis() + seconds * 1000L);
    }

    /** slot 0 = botão direito, 1 = shift + direito, 2 = tecla F. */
    private void trigger(Player p, Def d, int slot) {
        if (isSilenced(p)) {
            say(p, "Você está amaldiçoado: habilidades anuladas", 0x8070C0);
            return;
        }
        Ability ab = d.ab[slot];
        double scale = 1.0;
        String key = ab.id;

        // Cópia Perfeita: o Camaleão usa as habilidades da arma de quem ele copiou
        if (d.id.equals("chameleon")) {
            Long until = disguiseUntil.get(p.getUniqueId());
            UUID tid = disguiseTarget.get(p.getUniqueId());
            if (until != null && until > System.currentTimeMillis() && tid != null && slot != 2) {
                Player target = Bukkit.getPlayer(tid);
                if (target != null) {
                    Def td = defOf(target.getInventory().getItemInMainHand());
                    if (td != null && !td.id.equals("chameleon")) {
                        ab = td.ab[slot];
                        scale = 0.8;
                        key = "perf_" + ab.id;
                    }
                }
            }
        }
        if (cooling(p, key, ab.name)) return;
        boolean ok = Boolean.TRUE.equals(ab.body.apply(new Cast(p, scale)));
        setCd(p, key, ok ? ab.cooldown : 2);
        if (ok) lastUse.put(p.getUniqueId(), new Use(ab, System.currentTimeMillis()));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        Action a = e.getAction();
        if (a != Action.RIGHT_CLICK_AIR && a != Action.RIGHT_CLICK_BLOCK) return;
        Def d = defOf(e.getItem());
        if (d == null) return;
        e.setUseItemInHand(Event.Result.DENY);
        e.setCancelled(true);
        Player p = e.getPlayer();
        trigger(p, d, p.isSneaking() ? 1 : 0);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        Def d = defOf(e.getOffHandItem()); // o que estava na mão principal
        if (d == null) return;
        e.setCancelled(true);
        trigger(e.getPlayer(), d, 2);
    }

    // ------------------------------------------------------------------ eventos de dano e movimento

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player v)) return;
        long now = System.currentTimeMillis();

        // Pacto de Sangue: -30% de dano para você, e o alvo do pacto sofre o mesmo golpe
        Long pu = pactUntil.get(v.getUniqueId());
        UUID pt = pactTarget.get(v.getUniqueId());
        if (pu != null && pt != null && pu > now) {
            e.setDamage(e.getDamage() * 0.7);
            Entity linked = Bukkit.getEntity(pt);
            if (linked instanceof LivingEntity le && le.isValid() && !le.equals(v)) {
                trueDamage(le, e.getFinalDamage());
                dust(le.getWorld(), le.getLocation().add(0, 1, 0), 12, 0.4, 0xE02030, 1.4f);
            }
        }

        // Morto-Vivo: segunda chance
        if (secondChance.contains(v.getUniqueId()) && v.getHealth() - e.getFinalDamage() <= 0) {
            secondChance.remove(v.getUniqueId());
            e.setCancelled(true);
            double max = v.getAttribute(Attribute.MAX_HEALTH) != null ? v.getAttribute(Attribute.MAX_HEALTH).getValue() : 20.0;
            v.setHealth(max);
            v.setFireTicks(0);
            v.setInvulnerable(true);
            v.getWorld().playSound(v.getLocation(), Sound.ENTITY_ZOMBIE_VILLAGER_CURE, SoundCategory.PLAYERS, 2f, 0.8f);
            v.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, v.getLocation().add(0, 1, 0), 60, 0.5, 0.8, 0.5, 0.3);
            say(v, "MORTO-VIVO: segunda chance!", 0x7EC850);
            setCd(v, "zombie_undead", 120);
            later(() -> v.setInvulnerable(false), 80L);
        }
    }

    @EventHandler
    public void onMove(PlayerMoveEvent e) {
        Player p = e.getPlayer();
        Long until = possessed.get(p.getUniqueId());
        if (until == null) return;
        if (until <= System.currentTimeMillis()) {
            possessed.remove(p.getUniqueId());
            return;
        }
        Location from = e.getFrom();
        Location to = e.getTo();
        if (to == null) return;
        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        if (dx == 0 && dz == 0) return;
        Location inv = from.clone().add(-dx, to.getY() - from.getY(), -dz);
        inv.setYaw(to.getYaw());
        inv.setPitch(to.getPitch());
        e.setTo(inv);
    }

    @EventHandler
    public void onTarget(org.bukkit.event.entity.EntityTargetLivingEntityEvent e) {
        UUID owner = hordeOwner.get(e.getEntity().getUniqueId());
        if (owner == null || e.getTarget() == null) return;
        if (e.getTarget().getUniqueId().equals(owner) || hordeOwner.containsKey(e.getTarget().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler
    public void onHordeDeath(org.bukkit.event.entity.EntityDeathEvent e) {
        if (hordeOwner.remove(e.getEntity().getUniqueId()) != null) {
            e.getDrops().clear();
            e.setDroppedExp(0);
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        clearState(e.getEntity());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        clearState(e.getPlayer());
    }

    private void clearState(Player p) {
        UUID id = p.getUniqueId();
        possessed.remove(id);
        pactTarget.remove(id);
        pactUntil.remove(id);
        secondChance.remove(id);
        copies.remove(id);
        restoreGhost(p);
        endDisguise(p);
    }

    private void restoreGhost(Player p) {
        GameMode old = ghostRestore.remove(p.getUniqueId());
        if (old != null) p.setGameMode(old);
    }

    // ------------------------------------------------------------------ definição das armas

    private void add(Def d, Ability a1, Ability a2, Ability a3) {
        d.ab[0] = a1;
        d.ab[1] = a2;
        d.ab[2] = a3;
        defs.put(d.id, d);
        for (Ability a : d.ab) abilities.put(a.id, a);
    }

    private List<LivingEntity> foes(Location center, double r, Player caster) {
        List<LivingEntity> out = new ArrayList<>();
        for (Entity en : center.getWorld().getNearbyEntities(center, r, r, r)) {
            if (targetable(en, caster)) out.add((LivingEntity) en);
        }
        return out;
    }

    private void safeRestore(Player p, Location fallback) {
        restoreGhost(p);
        Location l = p.getLocation();
        if (!l.getBlock().isPassable() || !l.clone().add(0, 1, 0).getBlock().isPassable()) {
            Location fix = null;
            for (int y = 1; y <= 30; y++) {
                Location t = l.clone().add(0, y, 0);
                if (t.getBlock().isPassable() && t.clone().add(0, 1, 0).getBlock().isPassable()) {
                    fix = t;
                    break;
                }
            }
            p.teleport(fix != null ? fix : fallback);
        }
    }

    private static void line(World w, Location a, Location b, int rgb, float size) {
        Vector v = b.toVector().subtract(a.toVector());
        double len = v.length();
        if (len < 0.01) return;
        v.normalize();
        for (double d = 0; d < len; d += 0.5) dust(w, a.clone().add(v.clone().multiply(d)), 1, 0, rgb, size);
    }

    private void build() {
        // ============================================================ FANTASMA: Adaga Fantasma
        add(new Def("ghost", "Adaga Fantasma", "Fantasma", Material.IRON_SWORD, 0x6FF0E0, 4.0, -1.6),
                new Ability("ghost_phase", "Atravessar", 12, c -> {
                    Player p = c.p;
                    if (ghostRestore.containsKey(p.getUniqueId())) return false;
                    final Location start = p.getLocation();
                    final Vector dir = p.getEyeLocation().getDirection().normalize();
                    final int ticks = c.t(11);
                    final World w = p.getWorld();
                    ghostRestore.put(p.getUniqueId(), p.getGameMode());
                    p.setGameMode(GameMode.SPECTATOR);
                    w.playSound(start, Sound.ENTITY_PHANTOM_SWOOP, SoundCategory.PLAYERS, 2f, 0.6f);
                    final Set<UUID> hit = new HashSet<>();
                    run(new BukkitRunnable() {
                        int t = 0;

                        @Override
                        public void run() {
                            t++;
                            if (!p.isOnline() || p.isDead() || t > ticks) {
                                cancel();
                                if (p.isOnline() && !p.isDead()) safeRestore(p, start);
                                return;
                            }
                            Location next = p.getLocation().add(dir);
                            p.teleport(next);
                            w.spawnParticle(Particle.SOUL, next.clone().add(0, 1, 0), 6, 0.3, 0.5, 0.3, 0.02);
                            for (LivingEntity le : foes(next, 1.6, p)) {
                                if (hit.add(le.getUniqueId())) {
                                    trueDamage(le, c.d(3.0));
                                    w.spawnParticle(Particle.SOUL, le.getLocation().add(0, 1, 0), 15, 0.3, 0.5, 0.3, 0.05);
                                }
                            }
                        }
                    }, 0L, 1L);
                    return true;
                }),
                new Ability("ghost_haunt", "Assombrar", 40, c -> {
                    Player p = c.p;
                    LivingEntity t = look(p, 20);
                    if (t == null) return false;
                    final int ticks = c.t(160);
                    t.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, ticks, 0, false, false, true));
                    t.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, ticks, 0, false, false, true));
                    final World w = t.getWorld();
                    final Sound[] scary = {Sound.AMBIENT_CAVE, Sound.ENTITY_PHANTOM_AMBIENT, Sound.ENTITY_WARDEN_HEARTBEAT,
                            Sound.ENTITY_GHAST_AMBIENT, Sound.ENTITY_ENDERMAN_STARE};
                    run(new BukkitRunnable() {
                        int k = 0;

                        @Override
                        public void run() {
                            k += 8;
                            if (!t.isValid() || k > ticks) {
                                cancel();
                                return;
                            }
                            Location behind = t.getLocation().add(Math.random() * 6 - 3, 0, Math.random() * 6 - 3);
                            w.playSound(behind, scary[(int) (Math.random() * scary.length)], SoundCategory.PLAYERS, 1.5f, 0.6f + (float) Math.random() * 0.6f);
                            w.spawnParticle(Particle.SOUL, behind.clone().add(0, 1, 0), 8, 0.2, 0.6, 0.2, 0.02);
                            if (k % 40 == 0) trueDamage(t, c.d(1.0));
                        }
                    }, 0L, 8L);
                    return true;
                }),
                new Ability("ghost_possess", "Possessão", 60, c -> {
                    Player p = c.p;
                    LivingEntity t = look(p, 20);
                    if (!(t instanceof Player target)) return false;
                    final int ticks = c.t(160);
                    possessed.put(target.getUniqueId(), System.currentTimeMillis() + ticks * 50L);
                    target.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, ticks, 0, false, false, true));
                    World w = target.getWorld();
                    w.playSound(target.getLocation(), Sound.ENTITY_ELDER_GUARDIAN_CURSE, SoundCategory.PLAYERS, 1.5f, 1.2f);
                    run(new BukkitRunnable() {
                        int t2 = 0;

                        @Override
                        public void run() {
                            t2 += 20;
                            if (!target.isOnline() || t2 > ticks) {
                                cancel();
                                return;
                            }
                            List<ItemStack> hot = new ArrayList<>();
                            for (int i = 0; i < 9; i++) hot.add(target.getInventory().getItem(i));
                            Collections.shuffle(hot);
                            for (int i = 0; i < 9; i++) target.getInventory().setItem(i, hot.get(i));
                            w.spawnParticle(Particle.SOUL, target.getLocation().add(0, 1, 0), 10, 0.3, 0.6, 0.3, 0.03);
                        }
                    }, 0L, 20L);
                    say(target, "Você foi possuído: controles invertidos", 0x6FF0E0);
                    return true;
                }));

        // ============================================================ CAMALEÃO: Tridente Camaleão
        add(new Def("chameleon", "Tridente Camaleão", "Camaleão", Material.IRON_SHOVEL, 0xA080F0, 5.0, -2.0),
                new Ability("cham_copy", "Cópia", 20, c -> {
                    Player p = c.p;
                    LivingEntity t = look(p, 40);
                    if (t instanceof Player target) {
                        Use u = lastUse.get(target.getUniqueId());
                        if (u != null && System.currentTimeMillis() - u.at <= 3000
                                && !u.ab.id.startsWith("cham_")) {
                            List<Ability> list = copies.computeIfAbsent(p.getUniqueId(), k -> new ArrayList<>());
                            list.add(u.ab);
                            while (list.size() > 2) list.remove(0);
                            say(p, "Copiou: " + u.ab.name + " (" + list.size() + "/2)", 0xA080F0);
                            p.getWorld().spawnParticle(Particle.ENCHANT, p.getLocation().add(0, 1.5, 0), 40, 0.5, 0.5, 0.5, 0.5);
                            p.getWorld().playSound(p.getLocation(), Sound.ENTITY_ILLUSIONER_CAST_SPELL, SoundCategory.PLAYERS, 1f, 1.5f);
                            return true;
                        }
                    }
                    List<Ability> list = copies.get(p.getUniqueId());
                    if (list != null && !list.isEmpty()) {
                        Ability ab = list.remove(0);
                        say(p, "Usando cópia: " + ab.name, 0xA080F0);
                        ab.body.apply(new Cast(p, 0.8));
                        return true;
                    }
                    say(p, "Nada para copiar (mire em quem acabou de usar uma habilidade)", 0xA080F0);
                    return false;
                }),
                new Ability("cham_tongue", "Língua do Camaleão", 20, c -> {
                    Player p = c.p;
                    LivingEntity t = look(p, 16);
                    if (t == null) return false;
                    World w = p.getWorld();
                    Location from = p.getEyeLocation().subtract(0, 0.3, 0);
                    line(w, from, t.getEyeLocation(), 0xFF6A9A, 1.3f);
                    Vector pull = p.getLocation().toVector().subtract(t.getLocation().toVector());
                    pull.setY(0);
                    if (pull.lengthSquared() > 0.01) pull.normalize().multiply(1.5 * c.s);
                    pull.setY(0.4);
                    t.setVelocity(pull);
                    int stolen = 0;
                    PotionEffectType[] good = {PotionEffectType.SPEED, PotionEffectType.STRENGTH, PotionEffectType.RESISTANCE,
                            PotionEffectType.REGENERATION, PotionEffectType.JUMP_BOOST, PotionEffectType.ABSORPTION,
                            PotionEffectType.FIRE_RESISTANCE, PotionEffectType.INVISIBILITY, PotionEffectType.HASTE};
                    for (PotionEffectType type : good) {
                        PotionEffect pe = t.getPotionEffect(type);
                        if (pe == null) continue;
                        t.removePotionEffect(type);
                        p.addPotionEffect(new PotionEffect(type, pe.getDuration(), pe.getAmplifier(), false, true, true));
                        stolen++;
                    }
                    w.playSound(p.getLocation(), Sound.ENTITY_FROG_TONGUE, SoundCategory.PLAYERS, 2f, 1f);
                    if (stolen > 0) say(p, "Roubou " + stolen + " efeito(s)!", 0xA080F0);
                    return true;
                }),
                new Ability("cham_perfect", "Cópia Perfeita", 120, c -> {
                    Player p = c.p;
                    LivingEntity t = look(p, 30);
                    if (!(t instanceof Player target)) return false;
                    startDisguise(p, target, 40 * 20);
                    return true;
                }));

        // ============================================================ CORVO: Bico do Corvo
        add(new Def("raven", "Bico do Corvo", "Corvo", Material.IRON_PICKAXE, 0x6A5CC8, 5.0, -2.2),
                new Ability("raven_swarm", "Revoada", 18, c -> {
                    Player p = c.p;
                    final World w = p.getWorld();
                    final Location eye = p.getEyeLocation();
                    final Vector dir = eye.getDirection().normalize();
                    final Set<UUID> hit = new HashSet<>();
                    w.playSound(eye, Sound.ENTITY_BAT_TAKEOFF, SoundCategory.PLAYERS, 2f, 0.6f);
                    run(new BukkitRunnable() {
                        double d = 1.5;

                        @Override
                        public void run() {
                            if (d > 20) {
                                cancel();
                                return;
                            }
                            double spread = 0.6 + d * 0.22;
                            for (int i = 0; i < 14; i++) {
                                Vector off = new Vector(Math.random() - 0.5, Math.random() - 0.5, Math.random() - 0.5).multiply(spread * 2);
                                Location l = eye.clone().add(dir.clone().multiply(d)).add(off);
                                w.spawnParticle(Particle.SQUID_INK, l, 1, 0, 0, 0, 0.02);
                                dust(w, l, 1, 0, 0x2A2250, 1.4f);
                            }
                            for (LivingEntity le : foes(eye.clone().add(dir.clone().multiply(d)), spread + 2, p)) {
                                if (hit.contains(le.getUniqueId())) continue;
                                Vector rel = le.getLocation().add(0, 1, 0).toVector().subtract(eye.toVector());
                                double proj = rel.dot(dir);
                                double lat = rel.clone().subtract(dir.clone().multiply(proj)).length();
                                if (Math.abs(proj - d) < 2.0 && lat < spread + 0.6) {
                                    hit.add(le.getUniqueId());
                                    le.damage(c.d(4.0), p);
                                    le.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 60, 0, false, true, true));
                                }
                            }
                            d += 1.8;
                        }
                    }, 0L, 1L);
                    return true;
                }),
                new Ability("raven_wings", "Asas Negras", 30, c -> {
                    Player p = c.p;
                    final int ticks = c.t(80);
                    final World w = p.getWorld();
                    p.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, ticks + 140, 0, false, false, false));
                    p.setVelocity(new Vector(0, 0.9, 0));
                    w.playSound(p.getLocation(), Sound.ENTITY_PHANTOM_FLAP, SoundCategory.PLAYERS, 2f, 0.7f);
                    say(p, "ASAS NEGRAS: olhe para onde quer voar", 0x8070C0);
                    run(new BukkitRunnable() {
                        int t = 0;

                        @Override
                        public void run() {
                            t += 2;
                            if (!p.isOnline() || p.isDead() || t > ticks) {
                                cancel();
                                return;
                            }
                            if (t > 6) {
                                Vector v = p.getEyeLocation().getDirection().normalize().multiply(0.95);
                                p.setVelocity(v);
                            }
                            p.setFallDistance(0f);
                            w.spawnParticle(Particle.SQUID_INK, p.getLocation().add(0, 1, 0), 8, 0.6, 0.4, 0.6, 0.02);
                            dust(w, p.getLocation().add(0, 1, 0), 6, 0.7, 0x2A2250, 1.5f);
                        }
                    }, 0L, 2L);
                    return true;
                }),
                new Ability("raven_curse", "Maldição", 90, c -> {
                    Player p = c.p;
                    LivingEntity t = look(p, 25);
                    if (t == null) return false;
                    final int ticks = c.t(200);
                    t.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, ticks, 0, false, true, true));
                    freeze(t, ticks);
                    if (t instanceof Player tp) {
                        silenced.put(tp.getUniqueId(), System.currentTimeMillis() + ticks * 50L);
                        say(tp, "AMALDIÇOADO: preso e sem habilidades", 0x8070C0);
                    }
                    World w = p.getWorld();
                    w.playSound(t.getLocation(), Sound.ENTITY_WITHER_SPAWN, SoundCategory.PLAYERS, 1f, 1.6f);
                    run(new BukkitRunnable() {
                        int t2 = 0;

                        @Override
                        public void run() {
                            t2 += 2;
                            if (!t.isValid() || t2 > ticks) {
                                cancel();
                                return;
                            }
                            for (int i = 0; i < 12; i++) {
                                double ang = i * Math.PI / 6 + t2 * 0.2;
                                dust(w, t.getLocation().add(Math.cos(ang) * 0.9, 0.1 + (i % 4) * 0.5, Math.sin(ang) * 0.9), 1, 0, 0x2A2250, 1.3f);
                            }
                        }
                    }, 0L, 2L);
                    return true;
                }));

        // ============================================================ ZOMBIE: Machado Zombie
        add(new Def("zombie", "Machado Zombie", "Zombie", Material.IRON_AXE, 0x7EC850, 7.0, -3.0),
                new Ability("zombie_plague", "Praga", 25, c -> {
                    Player p = c.p;
                    LivingEntity first = look(p, 20);
                    if (first == null) return false;
                    final World w = p.getWorld();
                    final long end = System.currentTimeMillis() + (long) (10000 * c.s);
                    final Set<UUID> sick = new HashSet<>();
                    sick.add(first.getUniqueId());
                    w.playSound(first.getLocation(), Sound.ENTITY_ZOMBIE_INFECT, SoundCategory.PLAYERS, 2f, 0.7f);
                    run(new BukkitRunnable() {
                        @Override
                        public void run() {
                            if (System.currentTimeMillis() > end || sick.isEmpty()) {
                                cancel();
                                return;
                            }
                            List<LivingEntity> now = new ArrayList<>();
                            for (UUID id : new ArrayList<>(sick)) {
                                Entity en = Bukkit.getEntity(id);
                                if (en instanceof LivingEntity le && le.isValid() && !le.isDead()) now.add(le);
                                else sick.remove(id);
                            }
                            for (LivingEntity le : now) {
                                trueDamage(le, c.d(1.5));
                                dust(w, le.getLocation().add(0, 1, 0), 14, 0.4, 0x5AA028, 1.5f);
                                w.spawnParticle(Particle.HAPPY_VILLAGER, le.getLocation().add(0, 1, 0), 5, 0.4, 0.6, 0.4, 0);
                                for (LivingEntity near : foes(le.getLocation(), 4, p)) {
                                    if (sick.add(near.getUniqueId())) {
                                        w.playSound(near.getLocation(), Sound.ENTITY_ZOMBIE_INFECT, SoundCategory.PLAYERS, 1.2f, 1.2f);
                                        if (near instanceof Player np) say(np, "Você foi infectado!", 0x7EC850);
                                    }
                                }
                            }
                        }
                    }, 0L, 20L);
                    return true;
                }),
                new Ability("zombie_horde", "Horda", 45, c -> {
                    Player p = c.p;
                    final World w = p.getWorld();
                    LivingEntity focus = look(p, 25);
                    if (focus == null) {
                        double best = 20 * 20;
                        for (LivingEntity le : foes(p.getLocation(), 20, p)) {
                            double d = le.getLocation().distanceSquared(p.getLocation());
                            if (d < best) {
                                best = d;
                                focus = le;
                            }
                        }
                    }
                    final LivingEntity target = focus;
                    final int n = Math.max(2, (int) Math.round(4 * c.s));
                    for (int i = 0; i < n; i++) {
                        double ang = i * (Math.PI * 2 / n);
                        Location l = p.getLocation().add(Math.cos(ang) * 2.2, 0, Math.sin(ang) * 2.2);
                        org.bukkit.entity.Zombie z = w.spawn(l, org.bukkit.entity.Zombie.class, zz -> {
                            zz.setBaby(false);
                            zz.setShouldBurnInDay(false);
                            zz.setRemoveWhenFarAway(true);
                            zz.setCustomName(p.getName() + " (Horda)");
                            zz.setCustomNameVisible(false);
                            zz.getEquipment().setHelmet(new ItemStack(Material.IRON_HELMET));
                            zz.getEquipment().setHelmetDropChance(0f);
                        });
                        hordeOwner.put(z.getUniqueId(), p.getUniqueId());
                        if (target != null) z.setTarget(target);
                        w.spawnParticle(Particle.HAPPY_VILLAGER, l.clone().add(0, 1, 0), 15, 0.4, 0.6, 0.4, 0);
                        later(() -> {
                            hordeOwner.remove(z.getUniqueId());
                            if (z.isValid()) {
                                w.spawnParticle(Particle.POOF, z.getLocation().add(0, 1, 0), 15, 0.3, 0.6, 0.3, 0.02);
                                z.remove();
                            }
                        }, c.t(400));
                    }
                    w.playSound(p.getLocation(), Sound.ENTITY_ZOMBIE_AMBIENT, SoundCategory.PLAYERS, 3f, 0.5f);
                    say(p, "HORDA INVOCADA", 0x7EC850);
                    return true;
                }),
                new Ability("zombie_undead", "Morto-Vivo", 120, c -> {
                    Player p = c.p;
                    if (secondChance.contains(p.getUniqueId())) {
                        say(p, "Morto-Vivo já está armado", 0x7EC850);
                        return false;
                    }
                    secondChance.add(p.getUniqueId());
                    p.getWorld().playSound(p.getLocation(), Sound.ENTITY_ZOMBIE_AMBIENT, SoundCategory.PLAYERS, 2f, 0.5f);
                    p.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, p.getLocation().add(0, 1, 0), 30, 0.5, 0.8, 0.5, 0);
                    say(p, "MORTO-VIVO armado: na próxima morte você volta", 0x7EC850);
                    return false; // a recarga só começa quando a segunda chance é usada
                }));

        // ============================================================ VAMPIRO: Foice do Vampiro
        add(new Def("vampire", "Foice do Vampiro", "Vampiro", Material.IRON_HOE, 0xF0505A, 5.0, -1.8),
                new Ability("vamp_bleed", "Sangria", 20, c -> {
                    Player p = c.p;
                    final LivingEntity t = look(p, 20);
                    if (t == null) return false;
                    final World w = p.getWorld();
                    final int ticks = c.t(160);
                    w.playSound(t.getLocation(), Sound.ENTITY_PHANTOM_BITE, SoundCategory.PLAYERS, 1.5f, 0.7f);
                    say(p, "SANGRIA: quanto mais ele se mexe, mais sangra", 0xF0505A);
                    run(new BukkitRunnable() {
                        int k = 0;
                        Location last = t.getLocation();

                        @Override
                        public void run() {
                            k += 5;
                            if (!t.isValid() || t.isDead() || k > ticks) {
                                cancel();
                                return;
                            }
                            Location now = t.getLocation();
                            double moved = last.getWorld() == now.getWorld() ? Math.min(3.0, last.distance(now)) : 0;
                            last = now;
                            double dmg = c.d(0.25 + moved * 0.9);
                            trueDamage(t, dmg);
                            if (p.isOnline()) heal(p, dmg * 0.25);
                            dust(w, now.clone().add(0, 1, 0), 8, 0.3, 0xB01020, 1.4f);
                            w.spawnParticle(Particle.BLOCK, now.clone().add(0, 0.2, 0), 3, 0.2, 0.05, 0.2, Material.REDSTONE_BLOCK.createBlockData());
                        }
                    }, 0L, 5L);
                    return true;
                }),
                new Ability("vamp_pact", "Pacto de Sangue", 40, c -> {
                    Player p = c.p;
                    LivingEntity t = look(p, 18);
                    if (t == null) return false;
                    final int ticks = c.t(200);
                    pactTarget.put(p.getUniqueId(), t.getUniqueId());
                    pactUntil.put(p.getUniqueId(), System.currentTimeMillis() + ticks * 50L);
                    final World w = p.getWorld();
                    w.playSound(p.getLocation(), Sound.ENTITY_WITHER_AMBIENT, SoundCategory.PLAYERS, 1.5f, 1.4f);
                    say(p, "PACTO: você leva 30% menos dano e " + t.getName() + " sofre o mesmo golpe", 0xF0505A);
                    run(new BukkitRunnable() {
                        int k = 0;

                        @Override
                        public void run() {
                            k += 4;
                            Long u = pactUntil.get(p.getUniqueId());
                            if (!p.isOnline() || !t.isValid() || u == null || k > ticks || u < System.currentTimeMillis()) {
                                pactTarget.remove(p.getUniqueId());
                                pactUntil.remove(p.getUniqueId());
                                cancel();
                                return;
                            }
                            line(w, p.getLocation().add(0, 1, 0), t.getLocation().add(0, 1, 0), 0xB01020, 1.1f);
                        }
                    }, 0L, 4L);
                    return true;
                }),
                new Ability("vamp_moon", "Lua de Sangue", 70, c -> {
                    Player p = c.p;
                    final int secs = Math.max(1, (int) Math.round(10 * c.s));
                    World w = p.getWorld();
                    w.playSound(p.getLocation(), Sound.ENTITY_WITHER_SPAWN, SoundCategory.PLAYERS, 1.5f, 0.5f);
                    say(p, "LUA DE SANGUE", 0xF0505A);
                    run(new BukkitRunnable() {
                        int s = 0;

                        @Override
                        public void run() {
                            s++;
                            if (!p.isOnline() || p.isDead() || s > secs) {
                                cancel();
                                return;
                            }
                            Location pl = p.getLocation();
                            for (int i = 0; i < 40; i++) {
                                double ang = i * Math.PI / 20;
                                dust(w, pl.clone().add(Math.cos(ang) * 12, 0.2, Math.sin(ang) * 12), 1, 0, 0xB01020, 1.6f);
                            }
                            for (LivingEntity le : foes(pl, 12, p)) {
                                trueDamage(le, c.d(2.0));
                                heal(p, c.d(2.0));
                                dust(w, le.getLocation().add(0, 1, 0), 12, 0.4, 0xE02030, 1.4f);
                            }
                        }
                    }, 0L, 20L);
                    return true;
                }));

        // ============================================================ PARADOXO: Bastão Paradoxal
        add(new Def("paradox", "Bastão Paradoxal", "Paradoxo", Material.BREEZE_ROD, 0xE0A030, 4.0, -2.0),
                new Ability("para_echo", "Eco do Tempo", 15, c -> {
                    Player p = c.p;
                    final LivingEntity t = look(p, 30);
                    final World w = p.getWorld();
                    if (t != null) {
                        // inimigo: daqui a 3s ele volta para onde está agora
                        final Location mark = t.getLocation().clone();
                        dust(w, mark.clone().add(0, 1, 0), 30, 0.4, 0xE0A030, 1.6f);
                        w.playSound(mark, Sound.BLOCK_BEACON_ACTIVATE, SoundCategory.PLAYERS, 1.5f, 1.8f);
                        say(p, "ECO: " + t.getName() + " voltará a este ponto em 3s", 0xE0A030);
                        run(new BukkitRunnable() {
                            int k = 0;

                            @Override
                            public void run() {
                                k += 5;
                                if (!t.isValid()) {
                                    cancel();
                                    return;
                                }
                                dust(w, mark.clone().add(0, 0.2 + (k % 20) * 0.1, 0), 4, 0.3, 0xE0A030, 1.3f);
                                if (k >= c.t(60)) {
                                    cancel();
                                    w.spawnParticle(Particle.REVERSE_PORTAL, t.getLocation().add(0, 1, 0), 40, 0.4, 0.8, 0.4, 0.3);
                                    Location dest = mark.clone();
                                    dest.setYaw(t.getLocation().getYaw());
                                    dest.setPitch(t.getLocation().getPitch());
                                    t.teleport(dest);
                                    t.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, 60, 0, false, false, true));
                                    w.playSound(dest, Sound.ENTITY_ENDERMAN_TELEPORT, SoundCategory.PLAYERS, 1.5f, 0.5f);
                                }
                            }
                        }, 0L, 5L);
                        return true;
                    }
                    // sem alvo: você mesmo rebobina 5s
                    Deque<Snap> q = history.get(p.getUniqueId());
                    if (q == null || q.isEmpty()) return false;
                    Snap s = q.peekFirst();
                    w.spawnParticle(Particle.REVERSE_PORTAL, p.getLocation().add(0, 1, 0), 60, 0.4, 0.8, 0.4, 0.3);
                    Location dest = s.loc.clone();
                    dest.setYaw(p.getLocation().getYaw());
                    dest.setPitch(p.getLocation().getPitch());
                    p.teleport(dest);
                    p.setFallDistance(0f);
                    if (s.health > p.getHealth()) heal(p, s.health - p.getHealth());
                    w.playSound(dest, Sound.BLOCK_BEACON_DEACTIVATE, SoundCategory.PLAYERS, 1.5f, 1.8f);
                    say(p, "ECO: você voltou 5 segundos no tempo", 0xE0A030);
                    return true;
                }),
                new Ability("para_gravity", "Gravidade Invertida", 30, c -> {
                    Player p = c.p;
                    final World w = p.getWorld();
                    final Location center = p.getLocation();
                    List<LivingEntity> list = foes(center, 8, p);
                    if (list.isEmpty()) {
                        say(p, "Ninguém por perto", 0xE0A030);
                        return false;
                    }
                    w.playSound(center, Sound.ENTITY_BREEZE_WIND_BURST, SoundCategory.PLAYERS, 2f, 0.5f);
                    for (int i = 0; i < 40; i++) {
                        double ang = i * Math.PI / 20;
                        dust(w, center.clone().add(Math.cos(ang) * 8, 0.3, Math.sin(ang) * 8), 1, 0, 0xE0A030, 1.6f);
                    }
                    for (LivingEntity le : list) {
                        le.addPotionEffect(new PotionEffect(PotionEffectType.LEVITATION, c.t(50), 3, false, false, true));
                        final LivingEntity fe = le;
                        later(() -> {
                            if (fe.isValid()) {
                                fe.removePotionEffect(PotionEffectType.LEVITATION);
                                fe.setVelocity(new Vector(0, -1.2, 0));
                            }
                        }, c.t(50));
                        dust(w, le.getLocation().add(0, 1, 0), 15, 0.4, 0xFFD070, 1.4f);
                    }
                    say(p, "GRAVIDADE INVERTIDA", 0xE0A030);
                    return true;
                }),
                new Ability("para_stop", "Parada no Tempo", 55, c -> {
                    Player p = c.p;
                    World w = p.getWorld();
                    final int ticks = c.t(80);
                    p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, ticks, 1, false, true, true));
                    w.playSound(p.getLocation(), Sound.BLOCK_BEACON_POWER_SELECT, SoundCategory.PLAYERS, 3f, 0.5f);
                    say(p, "PARADA NO TEMPO", 0xE0A030);
                    List<LivingEntity> frozen = new ArrayList<>();
                    for (LivingEntity le : foes(p.getLocation(), 12, p)) {
                        freeze(le, ticks);
                        frozen.add(le);
                    }
                    run(new BukkitRunnable() {
                        int t = 0;

                        @Override
                        public void run() {
                            t += 2;
                            if (t > ticks) {
                                cancel();
                                return;
                            }
                            for (int i = 0; i < 24; i++) {
                                double ang = i * Math.PI / 12 + t * 0.1;
                                dust(w, p.getLocation().add(Math.cos(ang) * 12, 0.3, Math.sin(ang) * 12), 1, 0, 0xE0A030, 1.5f);
                            }
                            for (LivingEntity le : frozen) {
                                if (le.isValid()) {
                                    le.setVelocity(new Vector(0, Math.min(0, le.getVelocity().getY()), 0));
                                    dust(w, le.getLocation().add(0, 1, 0), 3, 0.3, 0xFFD070, 1.2f);
                                }
                            }
                        }
                    }, 0L, 2L);
                    return true;
                }));

        // ============================================================ ESPECTRO: Espada Espectral
        add(new Def("specter", "Espada Espectral", "Espectro", Material.NETHERITE_SWORD, 0xC8C8E0, 6.0, -2.2),
                new Ability("spec_swords", "Lâminas Fantasma", 25, c -> {
                    Player p = c.p;
                    final World w = p.getWorld();
                    final int ticks = c.t(160);
                    w.playSound(p.getLocation(), Sound.ENTITY_ALLAY_AMBIENT_WITH_ITEM, SoundCategory.PLAYERS, 2f, 0.6f);
                    say(p, "LÂMINAS FANTASMA: 4 espadas lutam por você", 0xC8C8E0);
                    run(new BukkitRunnable() {
                        int t = 0;

                        @Override
                        public void run() {
                            t += 2;
                            if (!p.isOnline() || p.isDead() || t > ticks) {
                                cancel();
                                return;
                            }
                            Location base = p.getLocation().add(0, 1.2, 0);
                            for (int s = 0; s < 4; s++) {
                                double ang = t * 0.25 + s * Math.PI / 2;
                                Location hilt = base.clone().add(Math.cos(ang) * 2.2, Math.sin(t * 0.1 + s) * 0.4, Math.sin(ang) * 2.2);
                                for (int k = 0; k < 4; k++) {
                                    Location l = hilt.clone().add(0, k * 0.25 - 0.4, 0);
                                    dust(w, l, 1, 0, k == 3 ? 0xFFFFFF : 0xC8E8FF, 1.1f);
                                }
                                w.spawnParticle(Particle.END_ROD, hilt, 1, 0, 0, 0, 0);
                            }
                            if (t % 20 == 0) {
                                List<LivingEntity> list = foes(p.getLocation(), 7, p);
                                list.sort((a, b) -> Double.compare(a.getLocation().distanceSquared(p.getLocation()),
                                        b.getLocation().distanceSquared(p.getLocation())));
                                for (int i = 0; i < Math.min(4, list.size()); i++) {
                                    LivingEntity le = list.get(i);
                                    double ang = t * 0.25 + i * Math.PI / 2;
                                    Location hilt = base.clone().add(Math.cos(ang) * 2.2, 0, Math.sin(ang) * 2.2);
                                    line(w, hilt, le.getLocation().add(0, 1, 0), 0xE0F4FF, 1.3f);
                                    le.damage(c.d(3.0), p);
                                    w.spawnParticle(Particle.SWEEP_ATTACK, le.getLocation().add(0, 1, 0), 1);
                                    w.playSound(le.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 1f, 1.4f);
                                }
                            }
                        }
                    }, 0L, 2L);
                    return true;
                }),
                new Ability("spec_disarm", "Desarmar", 30, c -> {
                    Player p = c.p;
                    LivingEntity t = look(p, 15);
                    if (!(t instanceof Player tp)) return false;
                    ItemStack held = tp.getInventory().getItemInMainHand();
                    if (held == null || held.getType() == Material.AIR) return false;
                    ItemStack copy = held.clone();
                    tp.getInventory().setItemInMainHand(null);
                    World w = tp.getWorld();
                    org.bukkit.entity.Item drop = w.dropItem(tp.getEyeLocation(), copy);
                    drop.setPickupDelay(60);
                    Vector away = tp.getLocation().toVector().subtract(p.getLocation().toVector()).setY(0);
                    if (away.lengthSquared() > 0.01) away.normalize();
                    drop.setVelocity(away.multiply(0.6).setY(0.4));
                    w.spawnParticle(Particle.SWEEP_ATTACK, tp.getLocation().add(0, 1.2, 0), 1);
                    w.playSound(tp.getLocation(), Sound.ITEM_SHIELD_BREAK, SoundCategory.PLAYERS, 2f, 1.2f);
                    say(tp, "Sua arma foi arrancada da mão!", 0xC8C8E0);
                    return true;
                }),
                new Ability("spec_judgement", "Julgamento Espectral", 55, c -> {
                    Player p = c.p;
                    final World w = p.getWorld();
                    final int wind = c.t(30);
                    p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, wind, 5, false, false, true));
                    w.playSound(p.getLocation(), Sound.ENTITY_WARDEN_SONIC_CHARGE, SoundCategory.PLAYERS, 3f, 0.8f);
                    say(p, "JULGAMENTO ESPECTRAL...", 0xC8C8E0);
                    run(new BukkitRunnable() {
                        int t = 0;

                        @Override
                        public void run() {
                            t += 2;
                            if (!p.isOnline() || p.isDead()) {
                                cancel();
                                return;
                            }
                            Location pl = p.getLocation();
                            double h = Math.min(6, t * 0.35);
                            for (double y = 0; y < h; y += 0.5) dust(w, pl.clone().add(0, y, 0), 2, 0.25, 0xC8E8FF, 1.4f);
                            for (int i = 0; i < 30; i++) {
                                double ang = i * Math.PI / 15;
                                double r = 8.0 * (1.0 - (double) t / wind) + 0.5;
                                dust(w, pl.clone().add(Math.cos(ang) * r, 0.2, Math.sin(ang) * r), 1, 0, 0xC8C8E0, 1.3f);
                            }
                            if (t >= wind) {
                                cancel();
                                for (LivingEntity le : foes(pl, 8, p)) {
                                    le.damage(c.d(10.0), p);
                                    le.setVelocity(new Vector(0, 0.9, 0));
                                    w.spawnParticle(Particle.SWEEP_ATTACK, le.getLocation().add(0, 1, 0), 2);
                                }
                                w.spawnParticle(Particle.EXPLOSION, pl.clone().add(0, 1, 0), 6, 3, 0.5, 3, 0);
                                w.spawnParticle(Particle.END_ROD, pl.clone().add(0, 3, 0), 80, 3, 2, 3, 0.2);
                                w.playSound(pl, Sound.ENTITY_GENERIC_EXPLODE, SoundCategory.PLAYERS, 2.5f, 1.4f);
                                w.playSound(pl, Sound.ITEM_TRIDENT_THUNDER, SoundCategory.PLAYERS, 2f, 1.2f);
                            }
                        }
                    }, 0L, 2L);
                    return true;
                }));
    }

    // ------------------------------------------------------------------ Cópia Perfeita (disfarce)

    private void startDisguise(Player p, Player target, int ticks) {
        endDisguise(p);
        UUID id = p.getUniqueId();
        disguiseTarget.put(id, target.getUniqueId());
        disguiseUntil.put(id, System.currentTimeMillis() + ticks * 50L);
        p.displayName(Component.text(target.getName()));
        p.playerListName(Component.text(target.getName()));
        try {
            disguiseOriginal.put(id, p.getPlayerProfile());
            PlayerProfile cp = Bukkit.createProfile(p.getUniqueId(), target.getName());
            cp.setProperties(target.getPlayerProfile().getProperties());
            p.setPlayerProfile(cp);
            for (Player other : Bukkit.getOnlinePlayers()) {
                if (other.equals(p)) continue;
                other.hidePlayer(plugin, p);
                other.showPlayer(plugin, p);
            }
        } catch (Throwable ignored) {
            // se esta versão não permitir trocar a skin, ficam só o nome e o poder
        }
        p.getWorld().spawnParticle(Particle.POOF, p.getLocation().add(0, 1, 0), 40, 0.5, 0.8, 0.5, 0.1);
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_ILLUSIONER_CAST_SPELL, SoundCategory.PLAYERS, 2f, 1f);
        say(p, "CÓPIA PERFEITA: você é " + target.getName(), 0xA080F0);
        later(() -> {
            Long until = disguiseUntil.get(id);
            if (until != null && until <= System.currentTimeMillis() + 100) endDisguise(p);
        }, ticks + 2L);
    }

    private void endDisguise(Player p) {
        UUID id = p.getUniqueId();
        if (disguiseTarget.remove(id) == null) return;
        disguiseUntil.remove(id);
        p.displayName(null);
        p.playerListName(null);
        PlayerProfile orig = disguiseOriginal.remove(id);
        if (orig != null) {
            try {
                p.setPlayerProfile(orig);
                for (Player other : Bukkit.getOnlinePlayers()) {
                    if (other.equals(p)) continue;
                    other.hidePlayer(plugin, p);
                    other.showPlayer(plugin, p);
                }
            } catch (Throwable ignored) {
                // nada a restaurar
            }
        }
        if (p.isOnline()) say(p, "A Cópia Perfeita acabou", 0xA080F0);
    }
}
