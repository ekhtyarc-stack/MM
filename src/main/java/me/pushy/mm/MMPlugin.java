package me.pushy.mm;

import java.io.File;
import java.io.IOException;
import java.util.*;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

public class MMPlugin extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {

    private static final List<String> ROLES = Arrays.asList("diamond", "gold", "iron", "nitric", "cop");

    private final Set<String> members = new LinkedHashSet<>();
    private final Map<String, String> roles = new LinkedHashMap<>();
    private final Set<String> died = new HashSet<>();
    private final Map<String, Integer> warnings = new HashMap<>();
    private boolean invisibleRule;
    private NamespacedKey rodKey;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        rodKey = new NamespacedKey(this, "mafia_rod");
        load();
        Bukkit.getPluginManager().registerEvents(this, this);
        for (String name : new String[]{"mafia", "mafiarod"}) {
            getCommand(name).setExecutor(this);
            getCommand(name).setTabCompleter(this);
        }
        Bukkit.getScheduler().runTaskTimer(this, this::checkVisible, 20L, 20L);
    }

    private String owner() {
        return getConfig().getString("owner", "pushy_plans");
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    // ---------- saving ----------
    private void load() {
        YamlConfiguration data = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "data.yml"));
        members.addAll(data.getStringList("members"));
        for (String entry : data.getStringList("roles")) {
            String[] parts = entry.split(":", 2);
            if (parts.length == 2) roles.put(parts[0], parts[1]);
        }
        invisibleRule = data.getBoolean("invisible-rule");
    }

    private void save() {
        YamlConfiguration data = new YamlConfiguration();
        data.set("members", new ArrayList<>(members));
        List<String> list = new ArrayList<>();
        for (Map.Entry<String, String> e : roles.entrySet()) list.add(e.getKey() + ":" + e.getValue());
        data.set("roles", list);
        data.set("invisible-rule", invisibleRule);
        try {
            data.save(new File(getDataFolder(), "data.yml"));
        } catch (IOException e) {
            getLogger().warning("Could not save data.yml: " + e.getMessage());
        }
    }

    // ---------- commands ----------
    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        try {
            return run(sender, command, args);
        } catch (Throwable t) {
            // show the real error in chat so it can be fixed
            sender.sendMessage("§cM|M error: " + t);
            getLogger().log(java.util.logging.Level.SEVERE, "Command failed", t);
            return true;
        }
    }

    private boolean run(CommandSender sender, Command command, String[] args) {
        if (!(sender instanceof Player) || !sender.getName().equalsIgnoreCase(owner())) {
            sender.sendMessage("§cOnly " + owner() + " can use M|M commands.");
            return true;
        }
        Player player = (Player) sender;

        if (command.getName().equalsIgnoreCase("mafiarod")) {
            giveRod(player);
            return true;
        }
        if (args.length == 0) return help(player);
        String sub = key(args[0]);

        if (sub.equals("rod")) {
            giveRod(player);
        } else if (sub.equals("member")) {
            if (args.length >= 2 && args[1].equalsIgnoreCase("list")) {
                msg(player, "Members (" + members.size() + "): " + String.join(", ", members));
            } else if (args.length >= 3 && validName(args[2])) {
                String name = key(args[2]);
                if (args[1].equalsIgnoreCase("add")) {
                    msg(player, members.add(name) ? args[2] + " added to the mafia." : args[2] + " is already in the mafia.");
                } else if (args[1].equalsIgnoreCase("remove")) {
                    warnings.remove(name);
                    msg(player, members.remove(name) ? args[2] + " removed from the mafia." : args[2] + " is not in the mafia.");
                } else {
                    return help(player);
                }
                save();
            } else {
                return help(player);
            }
        } else if (sub.equals("invisible")) {
            if (args.length >= 2 && args[1].equalsIgnoreCase("enabled")) invisibleRule = true;
            else if (args.length >= 2 && args[1].equalsIgnoreCase("disabled")) invisibleRule = false;
            else return help(player);
            warnings.clear();
            save();
            msg(player, "Invisible rule " + (invisibleRule ? "§aenabled" : "§cdisabled"));
        } else if (ROLES.contains(sub) || sub.equals("netherite")) {
            if (args.length < 2 || !validName(args[1])) return help(player);
            String role = sub.equals("netherite") ? "nitric" : sub;
            roles.put(key(args[1]), role);
            died.remove(key(args[1]));
            save();
            giveKit(args[1], role);
            msg(player, args[1] + " now has the " + role + " role.");
        } else if (sub.equals("clear")) {
            if (args.length < 2) return help(player);
            died.remove(key(args[1]));
            msg(player, roles.remove(key(args[1])) != null ? "Role cleared for " + args[1] : args[1] + " has no role.");
            save();
        } else {
            return help(player);
        }
        return true;
    }

    private static boolean validName(String name) {
        return name.matches("[A-Za-z0-9_.*]{1,32}");
    }

    private void msg(Player p, String text) {
        p.sendMessage("§8[§4M|M§8] §7" + text);
    }

    private boolean help(Player p) {
        msg(p, "/mafiarod");
        msg(p, "/mafia member add|remove <player>  |  /mafia member list");
        msg(p, "/mafia invisible enabled|disabled");
        msg(p, "/mafia diamond|gold|iron|nitric|cop <player>");
        msg(p, "/mafia clear <player>");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        List<String> out = new ArrayList<>();
        if (!sender.getName().equalsIgnoreCase(owner()) || !command.getName().equalsIgnoreCase("mafia")) return out;
        List<String> options = new ArrayList<>();
        String first = key(args[0]);
        if (args.length == 1) {
            options.addAll(Arrays.asList("member", "invisible", "rod", "clear"));
            options.addAll(ROLES);
        } else if (args.length == 2 && first.equals("member")) {
            options.addAll(Arrays.asList("add", "remove", "list"));
        } else if (args.length == 2 && first.equals("invisible")) {
            options.addAll(Arrays.asList("enabled", "disabled"));
        } else if ((args.length == 2 && (ROLES.contains(first) || first.equals("clear")))
                || (args.length == 3 && first.equals("member"))) {
            for (Player p : Bukkit.getOnlinePlayers()) options.add(p.getName());
        }
        String typed = key(args[args.length - 1]);
        for (String o : options) if (key(o).startsWith(typed)) out.add(o);
        return out;
    }

    // ---------- rod ----------
    private void giveRod(Player p) {
        ItemStack rod = new ItemStack(Material.FISHING_ROD);
        ItemMeta meta = rod.getItemMeta();
        meta.setDisplayName("§4§lMafia Rod");
        meta.getPersistentDataContainer().set(rodKey, PersistentDataType.BYTE, (byte) 1);
        rod.setItemMeta(meta);
        p.getInventory().addItem(rod);
        msg(p, "You got the Mafia Rod.");
    }

    private boolean isRod(ItemStack item) {
        return item != null && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(rodKey, PersistentDataType.BYTE);
    }

    @EventHandler
    public void onHookHit(ProjectileHitEvent event) {
        if (!(event.getEntity() instanceof FishHook) || !(event.getHitEntity() instanceof Player)) return;
        FishHook hook = (FishHook) event.getEntity();
        if (!(hook.getShooter() instanceof Player)) return;
        Player thrower = (Player) hook.getShooter();
        Player target = (Player) event.getHitEntity();
        if (!thrower.getName().equalsIgnoreCase(owner())) return;
        if (!isRod(thrower.getInventory().getItemInMainHand()) && !isRod(thrower.getInventory().getItemInOffHand())) return;
        if (!isHeadHit(hook, target)) return;
        if (!members.contains(key(target.getName()))) {
            msg(thrower, target.getName() + " is not in the mafia.");
            return;
        }
        sendToVoid(target);
        hook.remove();
        msg(thrower, "Headshot! " + target.getName() + " was sent to the void.");
    }

    private boolean isHeadHit(FishHook hook, Player target) {
        BoundingBox box = target.getBoundingBox();
        double headBottom = box.getMaxY() - 0.55;
        Vector velocity = hook.getVelocity();
        Vector position = hook.getLocation().toVector();
        double hitY = position.getY();
        double speed = velocity.length();
        if (speed > 0.001) {
            Vector start = position.clone().subtract(velocity);
            RayTraceResult result = box.expand(0.3).rayTrace(start, velocity, speed * 3 + 1);
            if (result != null) hitY = result.getHitPosition().getY();
        }
        return hitY >= headBottom;
    }

    private void sendToVoid(Player p) {
        World world = p.getWorld();
        Location at = p.getLocation();
        p.leaveVehicle();
        p.teleport(new Location(world, at.getX(), world.getMinHeight() - 70, at.getZ()));
    }

    // ---------- invisible rule ----------
    private void checkVisible() {
        if (!invisibleRule) return;
        for (Player p : Bukkit.getOnlinePlayers()) {
            String name = key(p.getName());
            boolean safe = !members.contains(name) || p.isDead() || p.getGameMode() == GameMode.SPECTATOR
                    || p.isInvisible() || p.hasPotionEffect(PotionEffectType.INVISIBILITY)
                    || p.getLocation().getY() < p.getWorld().getMinHeight();
            if (safe) {
                warnings.remove(name);
                continue;
            }
            int left = warnings.containsKey(name) ? warnings.get(name) - 1 : 5;
            if (left <= 0) {
                warnings.remove(name);
                sendToVoid(p);
            } else {
                warnings.put(name, left);
                p.sendTitle("§c§lGO INVISIBLE!", "§7Void in §f" + left + "§7...", 0, 30, 5);
            }
        }
    }

    // ---------- roles ----------
    private void giveKit(String playerName, String role) {
        String kit = getConfig().getString("kits." + role, role);
        String command = getConfig().getString("kit-command", "vexbot givekit %kit% %player%")
                .replace("%kit%", kit).replace("%player%", playerName);
        CommandSender runner = Bukkit.getConsoleSender();
        if (getConfig().getBoolean("run-kit-as-owner")) {
            Player p = Bukkit.getPlayerExact(owner());
            if (p != null) runner = p;
        }
        if (!Bukkit.dispatchCommand(runner, command)) getLogger().warning("Command not found: " + command);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        String name = key(event.getEntity().getName());
        warnings.remove(name);
        if (roles.containsKey(name)) died.add(name);
    }

    private Location respawnPoint() {
        World world = Bukkit.getWorld(getConfig().getString("respawn.world", ""));
        if (world == null) world = Bukkit.getWorlds().get(0);
        return new Location(world, getConfig().getDouble("respawn.x") + 0.5,
                getConfig().getDouble("respawn.y"), getConfig().getDouble("respawn.z") + 0.5);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent event) {
        final Player p = event.getPlayer();
        final String name = key(p.getName());
        if (!died.remove(name)) return;
        final String role = roles.get(name);
        if (role == null) return;
        final Location point = respawnPoint();
        event.setRespawnLocation(point);
        if (!getConfig().getBoolean("respawn.every-death")) {
            roles.remove(name);
            save();
        }
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (!p.isOnline()) return;
            p.teleport(point);
            giveKit(p.getName(), role);
        }, 10L);
    }
}
