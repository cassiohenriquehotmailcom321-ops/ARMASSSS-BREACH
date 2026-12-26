package br.breach.origem;

import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

public final class OrigemPlugin extends JavaPlugin {
    private Abilities abilities;
    private Collapse collapse;
    private Invincibility invincibility;
    private Ritual ritual;
    private SentinelGear gear;
    private Weapons weapons;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        Items.init(this);
        abilities = new Abilities(this);
        collapse = new Collapse(this);
        getServer().getPluginManager().registerEvents(new OrigemListener(abilities, collapse), this);
        invincibility = new Invincibility(this, abilities, collapse);
        getServer().getPluginManager().registerEvents(invincibility, this);
        invincibility.start();
        ritual = new Ritual(this);
        getServer().getPluginManager().registerEvents(ritual, this);
        gear = new SentinelGear(this);
        getServer().getPluginManager().registerEvents(gear, this);
        weapons = new Weapons(this);
        getServer().getPluginManager().registerEvents(weapons, this);

        PluginCommand cmd = getCommand("origem");
        if (cmd != null) {
            OrigemCommand handler = new OrigemCommand(this, collapse, ritual, weapons);
            cmd.setExecutor(handler);
            cmd.setTabCompleter(handler);
        }
        getLogger().info("Coração Primordial carregado.");
    }

    @Override
    public void onDisable() {
        if (weapons != null) weapons.shutdown();
        if (gear != null) gear.shutdown();
        if (invincibility != null) invincibility.shutdown();
        if (collapse != null) collapse.shutdown();
        if (abilities != null) abilities.shutdown();
    }
}
