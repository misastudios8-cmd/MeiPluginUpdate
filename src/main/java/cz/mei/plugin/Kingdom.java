package cz.mei.plugin;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.Sign;
import org.bukkit.block.sign.Side;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.generator.BlockPopulator;
import org.bukkit.generator.LimitedRegion;
import org.bukkit.generator.WorldInfo;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.trim.TrimMaterial;
import org.bukkit.inventory.meta.trim.TrimPattern;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/** VroTitanovo kralovstvi (Nether 5000 5000), karneval a outposty. */
final class Kingdom extends BlockPopulator implements Listener {
    static final UUID OWNER = new UUID(0, 2);
    static final int X = 5000, Z = 5000, Y = 34, W = 250;

    private enum Role { GUARD, KING, TRADER, VISITOR, PRISONER, BANDIT, OUTPOST, FARMER, ECHO, ENDER, LEADER, RAIDER, MINIGAME, ROAMER, LORD, PATROL, RUNNER, DICE }
    private record Post(Role role, double x, double y, double z, float yaw, int stall) {}
    private record Offer(Material want, int wantAmount, Material give, int giveAmount) {}

    private static final Offer[] OFFERS = {
            new Offer(Material.ANCIENT_DEBRIS, 1, Material.GOLDEN_APPLE, 8),
            new Offer(Material.ANCIENT_DEBRIS, 2, Material.TOTEM_OF_UNDYING, 1),
            new Offer(Material.DIAMOND, 4, Material.ENDER_PEARL, 16),
            new Offer(Material.DIAMOND, 8, Material.EXPERIENCE_BOTTLE, 32),
            new Offer(Material.EMERALD, 10, Material.FIREWORK_ROCKET, 32),
            new Offer(Material.GOLD_INGOT, 6, Material.COOKED_BEEF, 32),
            new Offer(Material.IRON_INGOT, 12, Material.COBWEB, 8),
            new Offer(Material.NETHER_WART, 16, Material.WIND_CHARGE, 16)};

    private final Main plugin;
    private final Map<String, Bots.Bot> live = new HashMap<>();
    private final Set<String> dead = new HashSet<>();
    private final Set<String> built = new HashSet<>();
    private final List<Post> castle = new ArrayList<>();
    private int ticks, nextFake = 200, kingTotems = 10;
    private static final UUID RAIDERS = new UUID(0, 3);
    private final List<org.bukkit.entity.HappyGhast> ghasts = new ArrayList<>();
    private org.bukkit.entity.Minecart cart;
    private int cartWait;
    private final List<org.bukkit.entity.Entity> displays = new ArrayList<>();

    Kingdom(Main plugin) {
        this.plugin = plugin;
        posts();
    }

    void start() {
        loadCastle();
        for (World w : Bukkit.getWorlds()) if (w.getEnvironment() == World.Environment.NETHER) w.getPopulators().add(this);
        built.addAll(plugin.getConfig().getStringList("built-outposts"));
    }

    private void add(Role role, double x, double y, double z, float yaw, int stall) {
        castle.add(new Post(role, X + x + 0.5, y, Z + z + 0.5, yaw, stall));
    }

    private void posts() {
        add(Role.KING, 0, Y + 6, -186, 0, -1);
        for (int i = 0; i < 15; i++) for (int s : new int[]{-12, 12}) add(Role.GUARD, s, Y + 1, -172 + i * 8, s < 0 ? -90 : 90, -1);
        for (int s : new int[]{-22, -18, 18, 22}) add(Role.GUARD, s, Y + 1, W + 2, 0, -1); // hlavni brana
        for (int s : new int[]{-12, -10, 10, 12}) add(Role.GUARD, s, Y + 1, 43, 0, -1);   // vstup do sine
        for (int x : new int[]{-118, 108}) for (int s : new int[]{-8, -6, 6, 8}) add(Role.GUARD, x, Y + 1, -40 + s, x < 0 ? 90 : -90, -1);
        for (int i = 0; i < 16; i++) add(Role.GUARD, 130 + (i % 4) * 26, Y + 1, -96 + (i / 4) * 46, i * 67, -1); // sklad
        for (int i = 0; i < 10; i++) add(Role.GUARD, -180 + (i % 5) * 12, Y + 1, -70 + (i / 5) * 60, i * 90, -1); // jidelna
        for (int z = 70; z < W; z += 36) for (int s : new int[]{-14, 14}) add(Role.GUARD, s, Y + 1, z, s < 0 ? -90 : 90, -1);
        for (int x = -108; x <= 108; x += 12) add(Role.PRISONER, x, Y - 11, -150 + Math.floorMod(x, 3) * 48, x * 7, -1);
        add(Role.MINIGAME, -10, Y + 1, W + 98, 0, -1);
        add(Role.DICE, 10, Y + 1, W + 98, 0, -1);
        for (int i = 0; i < 120; i++) { // dav na karnevalu
            add(Role.VISITOR, -92 + (i % 20) * 9.5, Y + 1, W + 30 + (i / 20) * 13, i * 53, -1);
        }
        for (int z = 56; z < W - 20; z += 48) for (int s : new int[]{-7, 7}) add(Role.PATROL, s, Y + 1, z, 0, -1);
        for (int i = 0; i < 8; i++) add(Role.RUNNER, 120 + i * 13, Y + 1, -92 + (i % 3) * 48, 0, -1);
        int n = 0;
        for (int z = W + 24; z <= W + 88; z += 16) {
            for (int x = -96; x <= 96; x += 16) {
                if (x == 0) continue;
                add(Role.TRADER, x, Y + 1, z, 0, n++);
                add(Role.VISITOR, x + 4, Y + 1, z + 6, 180, -1);
            }
        }
    }

    // ---------- bezici zivot ----------
    void tick() {
        ticks++;
        if (ticks % 40 == 0) manage();
        if (ticks >= nextFake) fakeDeath();
        if (ticks % 2400 == 0) raid();
        moveGhasts();
        moveCart();
    }

    private boolean playerNear(World w, double x, double y, double z, double range) {
        Location l = new Location(w, x, y, z);
        return w.getPlayers().stream().anyMatch(p -> p.getLocation().distanceSquared(l) < range * range);
    }

    private void manage() {
        for (World w : Bukkit.getWorlds()) {
            if (w.getEnvironment() == World.Environment.NETHER) {
                for (int i = 0; i < castle.size(); i++) post(w, "castle" + i, castle.get(i));
            }
            if (w.getEnvironment() != World.Environment.THE_END) outposts(w);
            if (w.getEnvironment() == World.Environment.NORMAL) {
                villages(w);
                cities(w);
                lordCastles(w);
            }
            roamers(w);
            if (w.getEnvironment() == World.Environment.THE_END) squads(w);
            if (w.getEnvironment() == World.Environment.NETHER) underPosts(w);
        }
        live.entrySet().removeIf(e -> {
            Bots.Bot b = e.getValue();
            if (!b.entity.isValid()) return true;
            if (b.forced != null) {
                Player p = Bukkit.getPlayer(b.forced);
                if (p == null || p.isDead() || !p.getWorld().equals(b.entity.getWorld())
                        || p.getLocation().distanceSquared(b.entity.getLocation()) > 500 * 500) b.forced = null;
            }
            if (b.forced == null && !playerNear(b.entity.getWorld(), b.entity.getX(), b.entity.getY(), b.entity.getZ(), 180)) {
                b.entity.remove();
                return true;
            }
            return false;
        });
        intruders();
        tunnelFog();
        mist();
        displays.removeIf(d -> {
            if (d.isValid() && playerNear(d.getWorld(), d.getX(), d.getY(), d.getZ(), 90)) return false;
            d.remove();
            return true;
        });
        endSight();
    }

    private void villages(World w) {
        for (Player p : w.getPlayers()) {
            int i = Math.floorDiv(p.getLocation().getBlockX(), 700), j = Math.floorDiv(p.getLocation().getBlockZ(), 700);
            int x = i * 700 + 100, z = j * 700 + 120;
            if (Math.hypot(p.getX() - x, p.getZ() - z) > 90 || !w.isChunkLoaded(x >> 4, z >> 4)) continue;
            String key = "village:" + w.getName() + ":" + i + ":" + j;
            int y = w.getHighestBlockYAt(x, z, HeightMap.OCEAN_FLOOR);
            if (built.add(key)) {
                buildVillage(w, x, y, z, Math.floorMod(i + j, 4) == 0);
                plugin.getConfig().set("built-outposts", new ArrayList<>(built));
                plugin.saveConfig();
            }
            for (int k = 0; k < 2 + Math.floorMod(i * 3 + j, 4); k++) {
                post(w, key + ":" + k, new Post(Role.FARMER, x - 4 + k * 2.5, y + 2, z + 3.5, k * 80, -1));
            }
        }
    }

    void cleanup() {
        displays.forEach(org.bukkit.entity.Entity::remove);
        if (cart != null) cart.remove();
    }

    private void mist() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            Location l = p.getLocation();
            if (p.getWorld().getEnvironment() != World.Environment.NETHER || l.getY() >= 0) continue;
            var s = Landmarks.at(p.getWorld().getSeed(), l.getBlockX(), l.getBlockZ());
            if (s != null && s.type() == Landmarks.Type.FOREST) p.spawnParticle(Particle.WHITE_ASH, l.add(0, 3, 0), 600, 12, 5, 12);
        }
    }

    /** Mesto: devet vesnic vedle sebe, kazdych 4000 bloku. */
    private void cities(World w) {
        for (Player p : w.getPlayers()) {
            int i = Math.floorDiv(p.getLocation().getBlockX(), 4000), j = Math.floorDiv(p.getLocation().getBlockZ(), 4000);
            int x = i * 4000 + 2600, z = j * 4000 + 2600;
            if (Math.hypot(p.getX() - x, p.getZ() - z) > 100 || !w.isChunkLoaded(x >> 4, z >> 4)) continue;
            String key = "city:" + w.getName() + ":" + i + ":" + j;
            int y = w.getHighestBlockYAt(x, z, HeightMap.OCEAN_FLOOR);
            if (built.add(key)) {
                for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) buildVillage(w, x + a * 30, y, z + b * 30, a == 1 && b == 1);
                plugin.getConfig().set("built-outposts", new ArrayList<>(built));
                plugin.saveConfig();
            }
            for (int k = 0; k < 18; k++) {
                int hx = x + (k % 3 - 1) * 30, hz = z + (k / 6 - 1) * 30;
                int floor = w.getHighestBlockYAt(hx + (k / 3 % 2), hz, HeightMap.OCEAN_FLOOR);
                post(w, key + ":v" + k, new Post(Role.FARMER, hx + (k / 3 % 2) * 2 + 0.5, floor + 1, hz + 0.5, k * 40, -1));
            }
        }
    }

    private void roamers(World w) {
        for (Player p : w.getPlayers()) {
            if (!p.isOnGround() || p.getLocation().getY() < w.getSeaLevel() - 40 && w.getEnvironment() == World.Environment.NORMAL) continue;
            if (p.getLocation().getY() < 0) continue;
            int i = Math.floorDiv(p.getLocation().getBlockX(), 900), j = Math.floorDiv(p.getLocation().getBlockZ(), 900);
            if (Math.floorMod(i + j * 3, 3) != 1) continue;
            String key = "null:" + w.getName() + ":" + i + ":" + j;
            Location base = p.getLocation().add(-30, 0, 20);
            if (!w.isChunkLoaded(base.getBlockX() >> 4, base.getBlockZ() >> 4)) continue;
            for (int k = 0; k < 5; k++) {
                int x = base.getBlockX() + k * 2, z = base.getBlockZ() + (k % 2) * 3;
                int y = w.getEnvironment() == World.Environment.NETHER ? netherFloor(w, x, z) : w.getHighestBlockYAt(x, z);
                Role role = w.getEnvironment() == World.Environment.NETHER && Math.floorMod(j, 2) == 0 ? Role.OUTPOST : Role.ROAMER;
                if (y > w.getMinHeight()) post(w, key + ":" + k, new Post(role, x + 0.5, y + 1, z + 0.5, k * 70, -1));
            }
        }
    }

    /** Hrad s kralem na trunu, kazdych 2500 bloku. */
    private void lordCastles(World w) {
        for (Player p : w.getPlayers()) {
            int i = Math.floorDiv(p.getLocation().getBlockX(), 2500), j = Math.floorDiv(p.getLocation().getBlockZ(), 2500);
            int x = i * 2500 + 1300, z = j * 2500 + 900;
            if (Math.hypot(p.getX() - x, p.getZ() - z) > 100 || !w.isChunkLoaded(x >> 4, z >> 4)) continue;
            String key = "lord:" + w.getName() + ":" + i + ":" + j;
            int y = w.getHighestBlockYAt(x, z, HeightMap.OCEAN_FLOOR);
            if (built.add(key)) {
                buildLordCastle(w, x, y, z);
                plugin.getConfig().set("built-outposts", new ArrayList<>(built));
                plugin.saveConfig();
            }
            int floor = y;
            while (floor > w.getMinHeight() && w.getBlockAt(x + 3, floor, z + 3).getType() != Material.STONE_BRICKS) floor--;
            post(w, key + ":king", new Post(Role.LORD, x + 0.5, floor + 3, z - 15.5, 0, -1));
            for (int k = 0; k < 6; k++) {
                post(w, key + ":" + k, new Post(Role.OUTPOST, x + (k % 2 == 0 ? -3.5 : 4.5), floor + 1, z - 12 + (k / 2) * 6,
                        k % 2 == 0 ? -90 : 90, -1));
            }
        }
    }

    private void buildLordCastle(World w, int x, int y, int z) {
        for (int dx = -22; dx <= 22; dx++) {
            for (int dz = -22; dz <= 22; dz++) {
                w.getBlockAt(x + dx, y, z + dz).setType(Material.STONE_BRICKS, false);
                boolean wall = Math.abs(dx) >= 20 || Math.abs(dz) >= 20;
                boolean tower = Math.abs(dx) >= 17 && Math.abs(dz) >= 17;
                boolean gate = dz >= 20 && Math.abs(dx) <= 3;
                int height = tower ? 18 : wall && !gate ? 9 + ((dx + dz) & 1) : 0;
                for (int h = 1; h <= 20; h++) {
                    w.getBlockAt(x + dx, y + h, z + dz).setType(h <= height ? Material.STONE_BRICKS : Material.AIR, false);
                }
            }
        }
        for (int dx = -2; dx <= 2; dx++) for (int dz = -18; dz <= -14; dz++) w.getBlockAt(x + dx, y + 1, z + dz).setType(Material.POLISHED_ANDESITE, false);
        for (int h = 2; h <= 6; h++) w.getBlockAt(x, y + h, z - 18).setType(Material.GOLD_BLOCK, false);
        for (int dz = -14; dz <= 20; dz++) w.getBlockAt(x, y, z + dz).setType(Material.RED_WOOL, false);
    }

    private void buildVillage(World w, int x, int y, int z, boolean ruined) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (int dx = -14; dx <= 14; dx++) {
            for (int dz = -14; dz <= 14; dz++) {
                w.getBlockAt(x + dx, y - 1, z + dz).setType(Material.DIRT, false);
                w.getBlockAt(x + dx, y, z + dz).setType(Material.GRASS_BLOCK, false);
                for (int h = 1; h <= 7; h++) w.getBlockAt(x + dx, y + h, z + dz).setType(Material.AIR, false);
            }
        }
        for (int[] house : new int[][]{{-12, -12}, {5, -12}, {-12, 6}}) {
            for (int a = 0; a <= 6; a++) {
                for (int b = 0; b <= 6; b++) {
                    int hx = x + house[0] + a, hz = z + house[1] + b;
                    boolean wall = a == 0 || a == 6 || b == 0 || b == 6;
                    for (int h = 1; h <= 4; h++) {
                        boolean door = a == 3 && b == (house[1] < 0 ? 6 : 0) && h <= 2;
                        if (wall && !door && !(ruined && r.nextInt(3) == 0)) {
                            w.getBlockAt(hx, y + h, hz).setType(a % 6 == 0 && b % 6 == 0 ? Material.OAK_LOG : Material.OAK_PLANKS, false);
                        }
                    }
                    if (!(ruined && r.nextInt(3) == 0)) w.getBlockAt(hx, y + 5, hz).setType(Material.SPRUCE_PLANKS, false);
                    if (ruined && r.nextInt(8) == 0) w.getBlockAt(hx, y + 1, hz).setType(Material.COBWEB, false);
                }
            }
            w.getBlockAt(x + house[0] + 1, y + 1, z + house[1] + 1).setType(Material.CHEST);
            w.getBlockAt(x + house[0] + 2, y + 1, z + house[1] + 1).setType(Material.CRAFTING_TABLE);
            w.getBlockAt(x + house[0] + 3, y + 1, z + house[1] + 1).setType(Material.FURNACE);
            if (w.getBlockAt(x + house[0] + 1, y + 1, z + house[1] + 1).getState() instanceof org.bukkit.block.Chest chest) {
                chest.getBlockInventory().addItem(new ItemStack(Material.BREAD, r.nextInt(2, 12)),
                        new ItemStack(Material.COBBLESTONE, r.nextInt(5, 64)), new ItemStack(Material.IRON_INGOT, r.nextInt(1, 6)));
            }
        }
        for (int dx = 4; dx <= 12; dx++) {
            for (int dz = 5; dz <= 12; dz++) {
                if (dz == 8) {
                    w.getBlockAt(x + dx, y, z + dz).setType(Material.WATER, false);
                } else {
                    w.getBlockAt(x + dx, y, z + dz).setType(Material.FARMLAND, false);
                    w.getBlockAt(x + dx, y + 1, z + dz).setType(Material.WHEAT, false);
                }
            }
        }
        if (ruined) w.getBlockAt(x, y, z).setType(Material.LAVA, false);
    }

    private void squads(World w) {
        for (Player p : w.getPlayers()) {
            int i = Math.floorDiv(p.getLocation().getBlockX(), 1000), j = Math.floorDiv(p.getLocation().getBlockZ(), 1000);
            String key = "end:" + i + ":" + j;
            if (live.containsKey(key + ":0") || dead.contains(key + ":0")) continue;
            if ((i == 0 && j == 0) || !p.isOnGround() || Math.floorMod(i * 5 + j, 2) != 0) continue;
            Location base = p.getLocation().add(28, 0, 14);
            if (!w.isChunkLoaded(base.getBlockX() >> 4, base.getBlockZ() >> 4)) continue;
            if (Math.random() < 0.3) endGhast(w, base, key);
            for (int k = 0; k < 10; k++) {
                double x = base.getX() + (k % 3) * 2.3 + Math.random(), z = base.getZ() + (k / 3) * 2.1 + Math.random();
                int y = w.getHighestBlockYAt((int) Math.floor(x), (int) Math.floor(z));
                if (y > w.getMinHeight()) post(w, key + ":" + k, new Post(k == 0 ? Role.LEADER : Role.ENDER, x, y + 1, z, 90, k));
            }
        }
    }

    /** End Guardian si te vsimne, jen kdyz se diva tvym smerem. */
    private void endSight() {
        for (var entry : live.entrySet()) {
            Bots.Bot b = entry.getValue();
            if (!(entry.getKey().startsWith("end:") || entry.getKey().startsWith("null:")) || b.forced != null) continue;
            for (Player p : b.entity.getWorld().getPlayers()) {
                if (p.getGameMode() != GameMode.SURVIVAL || p.getLocation().distanceSquared(b.entity.getLocation()) > 32 * 32) continue;
                var to = p.getLocation().toVector().subtract(b.entity.getLocation().toVector()).normalize();
                if (b.entity.getLocation().getDirection().dot(to) > 0.3 && b.entity.hasLineOfSight(p)) {
                    b.forced = p.getUniqueId();
                    b.entity.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.SPEED, 2400, 1));
                    b.entity.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.FIRE_RESISTANCE, 9600, 0));
                }
            }
        }
    }

    /** Zabanovani hraci bloudi zasnezenym lesem, v klecich sedi vezni. */
    private void underPosts(World w) {
        for (Player p : w.getPlayers()) {
            if (p.getLocation().getY() >= 0) continue;
            var s = Landmarks.cell(w.getSeed(), Math.floorDiv(p.getLocation().getBlockX(), Landmarks.CELL),
                    Math.floorDiv(p.getLocation().getBlockZ(), Landmarks.CELL));
            if (s == null || Math.hypot(p.getX() - s.x(), p.getZ() - s.z()) > 110) continue;
            String key = "under:" + s.x() + ":" + s.z() + ":";
            if (s.type() == Landmarks.Type.FOREST) {
                int k = 0;
                for (OfflinePlayer banned : Bukkit.getBannedPlayers()) {
                    if (k >= 15 || banned.getName() == null) continue;
                    String id = key + k;
                    post(w, id, new Post(Role.ECHO, s.x() - 28 + (k % 5) * 14, Landmarks.Y + 1, s.z() - 20 + (k / 5) * 18, k * 47, -1));
                    Bots.Bot b = live.get(id);
                    if (b != null && !b.name.equals(banned.getName())) {
                        b.name = banned.getName();
                        b.entity.customName(Component.text(b.name));
                        b.entity.setProfile(io.papermc.paper.datacomponent.item.ResolvableProfile.resolvableProfile().name(b.name).build());
                        var eq = b.entity.getEquipment();
                        eq.setItemInMainHand(null);
                        eq.setItemInOffHand(null);
                    }
                    k++;
                }
            } else if (s.type() == Landmarks.Type.CAGES) {
                for (int k = 0; k < 6; k++) {
                    post(w, key + k, new Post(Role.PRISONER, s.x() - 24.5 + (k % 3) * 24, Landmarks.Y + 15,
                            s.z() - 11.5 + (k / 3) * 24, k * 60, -1));
                }
            }
        }
    }

    private void tunnelFog() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            Location l = p.getLocation();
            if (p.getWorld().getEnvironment() == World.Environment.NETHER && Math.abs(l.getX() - X) < 9
                    && l.getZ() - Z > -18 && l.getZ() - Z < 200 && l.getY() > 5 && l.getY() < 28) {
                p.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.DARKNESS, 80, 0, false, false));
            }
        }
    }

    private void post(World w, String id, Post p) {
        if (live.containsKey(id) || dead.contains(id) || live.size() >= 320) return;
        if (!playerNear(w, p.x, p.y, p.z, id.startsWith("castle") ? 150 : 80) || !w.isChunkLoaded((int) p.x >> 4, (int) p.z >> 4)) return;
        Location l = new Location(w, p.x, p.y, p.z, p.yaw, 0);
        Bots.Type type = switch (p.role) {
            case GUARD, OUTPOST -> Bots.Type.CLOWN;
            case BANDIT -> Bots.Type.BANDIT;
            case RAIDER -> Bots.Type.BANDIT;
            case PATROL, RUNNER -> Bots.Type.CLOWN;
            case ROAMER -> Bots.Type.NULL;
            default -> Bots.Type.NORMAL;
        };
        Kits.Kit kit = plugin.kits.get(p.role == Role.KING ? "mace"
                : p.role == Role.ENDER || p.role == Role.LEADER ? "endguardian" : "sword");
        if (kit == null) return;
        Bots.Bot b = plugin.bots.spawn(OWNER, l, type, kit, p.role == Role.KING ? "VroTitan" : null);
        if (b == null) return;
        var e = b.entity.getEquipment();
        if (p.role == Role.VISITOR || p.role == Role.FARMER || p.role == Role.ECHO || p.role == Role.RUNNER
                || p.role == Role.PRISONER || (p.role == Role.OUTPOST && id.startsWith("null:"))) b.home = l.clone();
        if (p.role == Role.PRISONER) b.prisoner = true;
        if (p.role == Role.PATROL) {
            b.home = l.clone();
            b.route = new Location[]{l.clone(), l.clone().add(0, 0, 40)};
        }
        if (p.role == Role.DICE) {
            e.setHelmet(null);
            e.setChestplate(null);
            e.setLeggings(null);
            e.setBoots(null);
            text(l, "Dice game", "1 diamond", "30% chance", "win 3");
        }
        if (p.role == Role.TRADER) {
            Offer o = OFFERS[p.stall % OFFERS.length];
            displays.add(w.spawn(l.clone().add(-1.5, 2.3, 2), org.bukkit.entity.ItemDisplay.class, d -> {
                d.setPersistent(false);
                d.setItemStack(new ItemStack(o.give));
                d.setBillboard(org.bukkit.entity.Display.Billboard.VERTICAL);
            }));
        }
        if (p.role == Role.ENDER || p.role == Role.LEADER) {
            ItemStack[] a = {Bots.armor(Material.NETHERITE_HELMET, TrimPattern.SENTRY, TrimMaterial.AMETHYST),
                    Bots.armor(Material.NETHERITE_CHESTPLATE, TrimPattern.VEX, TrimMaterial.AMETHYST),
                    Bots.armor(Material.NETHERITE_LEGGINGS, TrimPattern.COAST, TrimMaterial.NETHERITE),
                    Bots.armor(Material.NETHERITE_BOOTS, TrimPattern.WILD, TrimMaterial.AMETHYST)};
            e.setHelmet(a[0]);
            e.setChestplate(a[1]);
            e.setLeggings(a[2]);
            e.setBoots(a[3]);
            e.setItemInOffHand(new ItemStack(p.role == Role.LEADER ? Material.TOTEM_OF_UNDYING : Material.SHIELD));
            b.archer = p.stall < 2;
        }
        if (p.role == Role.FARMER) {
            if (ThreadLocalRandom.current().nextBoolean()) {
                e.setHelmet(null);
                e.setChestplate(null);
                e.setLeggings(null);
                e.setBoots(null);
            }
            e.setItemInMainHand(new ItemStack(Material.IRON_HOE));
            e.setItemInOffHand(null);
        }
        if (p.role == Role.TRADER || p.role == Role.VISITOR || p.role == Role.PRISONER) {
            e.setHelmet(null);
            e.setChestplate(null);
            e.setLeggings(null);
            e.setBoots(null);
            e.setItemInMainHand(null);
            e.setItemInOffHand(null);
        }
        if (p.role == Role.KING) {
            String[] parts = {"HELMET", "CHESTPLATE", "LEGGINGS", "BOOTS"};
            ItemStack[] a = new ItemStack[4];
            for (int i = 0; i < 4; i++) a[i] = Bots.armor(Material.valueOf("NETHERITE_" + parts[i]), TrimPattern.SILENCE, TrimMaterial.NETHERITE);
            e.setHelmet(a[0]);
            e.setChestplate(a[1]);
            e.setLeggings(a[2]);
            e.setBoots(a[3]);
            e.setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
        }
        if (p.role == Role.TRADER) {
            Offer o = OFFERS[p.stall % OFFERS.length];
            if (p.stall % 2 == 0) sign(l, o);
            else text(l, "Selling", o.giveAmount + "x " + o.give.name().toLowerCase(), "for " + o.wantAmount + "x", o.want.name().toLowerCase());
        }
        if (p.role == Role.RAIDER) b.owner = RAIDERS;
        if (p.role == Role.ROAMER) {
            b.owner = RAIDERS;
            b.home = l.clone();
        }
        if (p.role == Role.LORD) {
            ThreadLocalRandom r = ThreadLocalRandom.current();
            TrimPattern[] patterns = {TrimPattern.SPIRE, TrimPattern.RIB, TrimPattern.WARD, TrimPattern.EYE, TrimPattern.TIDE};
            TrimMaterial[] materials = {TrimMaterial.GOLD, TrimMaterial.REDSTONE, TrimMaterial.AMETHYST, TrimMaterial.LAPIS, TrimMaterial.DIAMOND};
            TrimPattern pattern = patterns[r.nextInt(patterns.length)];
            TrimMaterial material = materials[r.nextInt(materials.length)];
            e.setHelmet(Bots.armor(Material.NETHERITE_HELMET, pattern, material));
            e.setChestplate(Bots.armor(Material.NETHERITE_CHESTPLATE, pattern, material));
            e.setLeggings(Bots.armor(Material.NETHERITE_LEGGINGS, pattern, material));
            e.setBoots(Bots.armor(Material.NETHERITE_BOOTS, pattern, material));
            e.setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
        }
        if (p.role == Role.MINIGAME) {
            e.setHelmet(null);
            e.setChestplate(null);
            e.setLeggings(null);
            e.setBoots(null);
            e.setItemInMainHand(new ItemStack(Material.BOW));
            text(l, "Strelnice", "vstup 1 emerald", "traf vozik", "vyhra: debris");
        }
        live.put(id, b);
    }

    private void text(Location l, String a, String b, String c, String d) {
        Block block = l.getBlock().getRelative(0, 0, 2);
        block.setType(Material.CRIMSON_SIGN, false);
        if (block.getState() instanceof Sign s) {
            var side = s.getSide(Side.FRONT);
            String[] lines = {a, b, c, d};
            for (int i = 0; i < 4; i++) side.line(i, Component.text(lines[i]));
            s.update();
        }
    }

    /** Banditi obcas prepadnou farmare. */
    private void raid() {
        List<Map.Entry<String, Bots.Bot>> farmers = live.entrySet().stream()
                .filter(e -> e.getKey().startsWith("village:") && e.getValue().entity.isValid()).toList();
        if (farmers.isEmpty()) return;
        var victim = farmers.get(ThreadLocalRandom.current().nextInt(farmers.size())).getValue();
        Location base = victim.entity.getLocation().add(18, 0, 0);
        for (int k = 0; k < 4; k++) {
            String id = "raid:" + ticks + ":" + k;
            int y = base.getWorld().getHighestBlockYAt(base.getBlockX(), base.getBlockZ() + k * 2);
            post(base.getWorld(), id, new Post(Role.RAIDER, base.getX(), y + 1, base.getZ() + k * 2, 90, -1));
            Bots.Bot raider = live.get(id);
            if (raider != null) {
                raider.forced = victim.entity.getUniqueId();
                victim.forced = raider.entity.getUniqueId();
            }
        }
    }

    private void moveCart() {
        World w = Bukkit.getWorlds().stream().filter(x -> x.getEnvironment() == World.Environment.NETHER).findFirst().orElse(null);
        if (w == null) return;
        double x = X + 10.5 + Math.sin(ticks / 25.0) * 6, y = Y + 2.5 + Math.sin(ticks / 17.0), z = Z + W + 112.5;
        if (cart != null && !cart.isValid()) cart = null;
        if (!playerNear(w, X, Y, Z + W + 100, 48) || !w.isChunkLoaded((int) x >> 4, (int) z >> 4)) {
            if (cart != null) cart.remove();
            cart = null;
            return;
        }
        if (cartWait > 0) { cartWait--; return; }
        Location to = new Location(w, x, y, z);
        if (cart == null) {
            cart = w.spawn(to, org.bukkit.entity.minecart.RideableMinecart.class, c -> {
                c.setPersistent(false);
                c.setGravity(false);
            });
        }
        cart.teleport(to);
    }

    @EventHandler
    public void shot(org.bukkit.event.entity.ProjectileHitEvent e) {
        if (cart == null || e.getHitEntity() != cart) return;
        e.setCancelled(true);
        e.getEntity().remove();
        cart.getWorld().dropItem(cart.getLocation(), new ItemStack(Material.ANCIENT_DEBRIS));
        cart.getWorld().playSound(cart.getLocation(), Sound.ENTITY_ITEM_BREAK, 1f, 1f);
        cart.remove();
        cart = null;
        cartWait = 100;
    }

    private void moveGhasts() {
        ghasts.removeIf(g -> {
            if (!g.isValid() || g.isDead()) return true;
            if (!playerNear(g.getWorld(), g.getX(), g.getY(), g.getZ(), 200)) {
                g.getPassengers().forEach(org.bukkit.entity.Entity::remove);
                g.remove();
                return true;
            }
            Location next = g.getLocation().add(g.getLocation().getDirection().setY(0).normalize().multiply(0.2));
            if (ticks % 200 == 0) next.setYaw(next.getYaw() + 60);
            g.teleport(next, io.papermc.paper.entity.TeleportFlag.EntityState.RETAIN_PASSENGERS);
            return false;
        });
    }

    private void endGhast(World w, Location base, String key) {
        var g = w.spawn(base.clone().add(0, 30, 0), org.bukkit.entity.HappyGhast.class, h -> {
            h.setPersistent(false);
            h.setAI(false);
            h.getEquipment().setItem(org.bukkit.inventory.EquipmentSlot.BODY, new ItemStack(Material.BLACK_HARNESS));
        });
        for (int k = 0; k < 4; k++) {
            String id = key + ":air" + k;
            post(w, id, new Post(Role.ENDER, base.getX(), base.getY() + 30, base.getZ(), 0, k));
            Bots.Bot b = live.get(id);
            if (b != null) g.addPassenger(b.entity);
        }
        ghasts.add(g);
    }

    private void sign(Location l, Offer o) {
        Block block = l.getBlock().getRelative(0, 0, 2);
        block.setType(Material.CRIMSON_SIGN, false);
        if (block.getState() instanceof Sign s) {
            var side = s.getSide(Side.FRONT);
            side.line(0, Component.text("Prodavam"));
            side.line(1, Component.text(o.giveAmount + "x " + o.give.name().toLowerCase()));
            side.line(2, Component.text("za " + o.wantAmount + "x"));
            side.line(3, Component.text(o.want.name().toLowerCase()));
            s.update();
        }
    }

    private void intruders() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            Location l = p.getLocation();
            if (p.getWorld().getEnvironment() != World.Environment.NETHER || p.getGameMode() != GameMode.SURVIVAL) continue;
            if (Math.abs(l.getX() - X) > W || Math.abs(l.getZ() - Z) > W || l.getY() < 0 || l.getY() > 120) continue;
            int clown = 0, worn = 0;
            for (ItemStack it : p.getInventory().getArmorContents()) {
                if (it == null) continue;
                worn++;
                if (it.getItemMeta() instanceof org.bukkit.inventory.meta.ArmorMeta m && m.hasTrim()
                        && it.getType().name().startsWith("NETHERITE") && m.getTrim().getPattern().equals(TrimPattern.SILENCE)
                        && m.getTrim().getMaterial().equals(TrimMaterial.REDSTONE)) clown++;
            }
            if (clown == 4 || (worn == 0 && p.isInvisible())
                    || (worn == 0 && p.hasPotionEffect(org.bukkit.potion.PotionEffectType.INVISIBILITY))) continue;
            for (Bots.Bot b : live.values()) {
                if (b.entity.getWorld().equals(p.getWorld()) && b.entity.getLocation().distanceSquared(l) < 400
                        && b.entity.hasLineOfSight(p) && !b.entity.getEquipment().getItemInMainHand().getType().isAir()) {
                    b.forced = p.getUniqueId();
                }
            }
        }
    }

    /** Ranu vrati jen napadeny. Pri zasahu krale jde cela armada. */
    void hit(Bots.Bot victim, Player p) {
        if ((!victim.owner.equals(OWNER) && !victim.owner.equals(RAIDERS)) || victim.entity.getEquipment().getItemInMainHand().getType().isAir()) return;
        victim.forced = p.getUniqueId();
        if (!victim.name.equals("VroTitan")) return;
        victim.entity.getWorld().playSound(victim.entity.getLocation(), Sound.ITEM_GOAT_HORN_SOUND_2, 6f, 1f);
        for (Bots.Bot b : live.values()) {
            if (!b.entity.getEquipment().getItemInMainHand().getType().isAir()) b.forced = p.getUniqueId();
        }
    }

    void died(Bots.Bot b) {
        live.entrySet().removeIf(e -> {
            if (e.getValue() != b) return false;
            dead.add(e.getKey());
            return true;
        });
    }

    /** Kral nema autototem: po popnuti se na chvili zastavi a da si novy. */
    @EventHandler(ignoreCancelled = true)
    public void totem(EntityResurrectEvent e) {
        Bots.Bot b = plugin.bots.bots.get(e.getEntity().getUniqueId());
        if (b == null || !b.name.equals("VroTitan") || kingTotems <= 0) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!b.entity.isValid()) return;
            kingTotems--;
            b.stun = 20;
            b.entity.getEquipment().setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
        }, 10L);
    }

    @EventHandler(ignoreCancelled = true)
    public void trade(PlayerDropItemEvent e) {
        var item = e.getItemDrop();
        Player p = e.getPlayer();
        for (var entry : live.entrySet()) {
            if (!entry.getKey().startsWith("castle")) continue;
            Post post = castle.get(Integer.parseInt(entry.getKey().substring(6)));
            Bots.Bot b = entry.getValue();
            if (post.role == Role.MINIGAME && item.getItemStack().getType() == Material.EMERALD
                    && b.entity.getWorld().equals(p.getWorld())
                    && b.entity.getLocation().distanceSquared(p.getLocation()) <= 25) {
                if (item.getItemStack().getAmount() > 1) {
                    ItemStack rest = item.getItemStack();
                    rest.setAmount(rest.getAmount() - 1);
                    item.setItemStack(rest);
                } else item.remove();
                b.entity.swingMainHand();
                p.getWorld().dropItem(p.getLocation(), new ItemStack(Material.BOW)).setPickupDelay(0);
                p.getWorld().dropItem(p.getLocation(), new ItemStack(Material.ARROW, 3)).setPickupDelay(0);
                return;
            }
            if (post.role == Role.DICE && item.getItemStack().getType() == Material.DIAMOND
                    && b.entity.getWorld().equals(p.getWorld())
                    && b.entity.getLocation().distanceSquared(p.getLocation()) <= 25) {
                if (item.getItemStack().getAmount() > 1) {
                    ItemStack rest = item.getItemStack();
                    rest.setAmount(rest.getAmount() - 1);
                    item.setItemStack(rest);
                } else item.remove();
                b.entity.swingMainHand();
                if (ThreadLocalRandom.current().nextInt(10) < 3) {
                    p.getWorld().dropItem(p.getLocation(), new ItemStack(Material.DIAMOND, 3)).setPickupDelay(0);
                }
                return;
            }
            if (post.role != Role.TRADER || !b.entity.getWorld().equals(p.getWorld())
                    || b.entity.getLocation().distanceSquared(p.getLocation()) > 25) continue;
            Offer o = OFFERS[post.stall % OFFERS.length];
            ItemStack stack = item.getItemStack();
            if (stack.getType() != o.want || stack.getAmount() < o.wantAmount) continue;
            item.setPickupDelay(200);
            b.stun = 50;
            b.entity.setRotation(b.entity.getLocation().getYaw(), 50);
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!item.isValid() || !b.entity.isValid()) return;
                int left = item.getItemStack().getAmount() - o.wantAmount;
                if (left > 0) {
                    ItemStack rest = item.getItemStack();
                    rest.setAmount(left);
                    item.setItemStack(rest);
                    item.setPickupDelay(0);
                } else item.remove();
                var chest = b.entity.getLocation().getBlock();
                for (int dx = -3; dx <= 3; dx++) {
                    for (int dz = -3; dz <= 3; dz++) {
                        if (chest.getRelative(dx, 0, dz).getState() instanceof org.bukkit.block.EnderChest lid) {
                            lid.open();
                            Bukkit.getScheduler().runTaskLater(plugin, lid::close, 30L);
                        }
                    }
                }
                var dir = p.getLocation().toVector().subtract(b.entity.getLocation().toVector()).normalize();
                b.entity.setRotation(b.entity.getLocation().setDirection(dir).getYaw(), 10);
                b.entity.swingMainHand();
                b.entity.getWorld().dropItem(b.entity.getEyeLocation(), new ItemStack(o.give, o.giveAmount))
                        .setVelocity(dir.multiply(0.3).setY(0.15));
            }, 30L);
            return;
        }
    }

    private void fakeDeath() {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        nextFake = ticks + (r.nextInt(8) == 0 ? 2 : r.nextInt(160, 440));
        List<Player> here = Bukkit.getOnlinePlayers().stream()
                .filter(p -> p.getWorld().getEnvironment() == World.Environment.NETHER
                        && Math.abs(p.getLocation().getX() - X) < W + 40 && Math.abs(p.getLocation().getZ() - Z) < W + 120)
                .map(p -> (Player) p).toList();
        if (here.isEmpty()) return;
        String[] names = {"davox", "Ryxx_", "kubajz_", "TomTheMiner", "lilly42", "xNoctis", "PandaPvP", "mrkev", "Zed_07"};
        String[] how = {" starved to death", " tried to swim in lava", " was slain by davox", " fell from a high place", " burned to death"};
        String name = names[r.nextInt(names.length)];
        for (Player p : here) {
            p.sendMessage(Component.text(name + how[r.nextInt(how.length)]));
            p.sendMessage(Component.text(name + " left the game", NamedTextColor.YELLOW));
            p.playSound(p.getLocation(), Sound.ENTITY_WITHER_SPAWN, 0.4f, 1f);
        }
    }

    // ---------- outposty kazdych 500 bloku ----------
    private void outposts(World w) {
        boolean nether = w.getEnvironment() == World.Environment.NETHER;
        for (Player p : w.getPlayers()) {
            if (nether && p.getLocation().getY() < 0) continue;
            int i = Math.floorDiv(p.getLocation().getBlockX(), 500), j = Math.floorDiv(p.getLocation().getBlockZ(), 500);
            int x = i * 500 + 250, z = j * 500 + 250;
            if (Math.hypot(p.getX() - x, p.getZ() - z) > 80 || !w.isChunkLoaded(x >> 4, z >> 4)) continue;
            if (nether && (Math.abs(x - X) < W + 60 && Math.abs(z - Z) < W + 130)) continue;
            String key = w.getName() + ":" + i + ":" + j;
            int y = nether ? netherFloor(w, x, z) : w.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
            if (built.add(key)) {
                buildOutpost(w, x, y, z, nether);
                plugin.getConfig().set("built-outposts", new ArrayList<>(built));
                plugin.saveConfig();
            } else if (nether) {
                y = netherFloor(w, x, z);
            }
            int count = nether ? 8 : 5 + Math.floorMod(i * 7 + j, 3);
            for (int k = 0; k < count; k++) {
                double a = Math.PI * 2 * k / count;
                post(w, key + ":" + k, new Post(nether ? Role.OUTPOST : Role.BANDIT,
                        x + 0.5 + Math.cos(a) * 5, y + 2, z + 0.5 + Math.sin(a) * 5, (float) Math.toDegrees(a) - 90, -1));
            }
        }
    }

    private int netherFloor(World w, int x, int z) {
        for (int y = 34; y < 100; y++) {
            if (w.getBlockAt(x, y, z).isEmpty() && w.getBlockAt(x, y + 6, z).isEmpty()) return y - 1;
        }
        return 64;
    }

    private void buildOutpost(World w, int x, int y, int z, boolean nether) {
        Material floor = nether ? Material.POLISHED_BLACKSTONE_BRICKS : Material.SPRUCE_PLANKS;
        Material post = nether ? Material.CRIMSON_STEM : Material.SPRUCE_LOG;
        Material roof = nether ? Material.RED_NETHER_BRICKS : Material.DARK_OAK_PLANKS;
        for (int dx = -8; dx <= 8; dx++) {
            for (int dz = -8; dz <= 8; dz++) {
                w.getBlockAt(x + dx, y, z + dz).setType(floor, false);
                for (int h = 1; h <= 9; h++) w.getBlockAt(x + dx, y + h, z + dz).setType(Material.AIR, false);
                if ((Math.abs(dx) == 8 || Math.abs(dz) == 8) && Math.abs(dx) > 2) w.getBlockAt(x + dx, y + 1, z + dz).setType(post, false);
            }
        }
        for (int dx : new int[]{-7, 4}) {
            for (int dz : new int[]{-7, 4}) {
                for (int a = 0; a <= 3; a++) for (int b = 0; b <= 3; b++) w.getBlockAt(x + dx + a, y + 4, z + dz + b).setType(roof, false);
                for (int h = 1; h <= 3; h++) {
                    w.getBlockAt(x + dx, y + h, z + dz).setType(post, false);
                    w.getBlockAt(x + dx + 3, y + h, z + dz + 3).setType(post, false);
                }
                w.getBlockAt(x + dx + 1, y + 1, z + dz + 1).setType(Material.CHEST);
            }
        }
        w.getBlockAt(x, y + 1, z).setType(Material.CAMPFIRE);
    }

    // ---------- hrad ----------
    /** Stavba je ulozena v castle.txt: kazdy radek je kvadr "x1 y1 z1 x2 y2 z2 blok" (x a z od stredu). */
    private record Box(int x1, int y1, int z1, int x2, int y2, int z2, org.bukkit.block.data.BlockData data) {}
    private final List<Box> boxes = new ArrayList<>();

    private void loadCastle() {
        try (var in = plugin.getResource("castle.txt");
             var reader = new java.io.BufferedReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8))) {
            Map<String, org.bukkit.block.data.BlockData> cache = new HashMap<>();
            for (String line; (line = reader.readLine()) != null; ) {
                String[] a = line.trim().split(" ");
                if (a.length != 7) continue;
                int[] n = new int[6];
                for (int k = 0; k < 6; k++) n[k] = Integer.parseInt(a[k]);
                boxes.add(new Box(X + n[0], n[1], Z + n[2], X + n[3], n[4], Z + n[5],
                        cache.computeIfAbsent(a[6], m -> Bukkit.createBlockData("minecraft:" + m))));
            }
        } catch (java.io.IOException e) {
            plugin.getLogger().severe("Hrad se nepodarilo nacist: " + e.getMessage());
        }
    }

    @Override
    public void populate(WorldInfo info, Random random, int cx, int cz, LimitedRegion g) {
        if (Math.abs(cx * 16 - X) > W + 32 || cz * 16 - Z < -W - 32 || cz * 16 - Z > W + 340) return;
        for (Box b : boxes) {
            int minX = Math.max(b.x1, cx * 16), maxX = Math.min(b.x2, cx * 16 + 15);
            int minZ = Math.max(b.z1, cz * 16), maxZ = Math.min(b.z2, cz * 16 + 15);
            for (int x = minX; x <= maxX; x++)
                for (int y = b.y1; y <= b.y2; y++)
                    for (int z = minZ; z <= maxZ; z++)
                        if (g.isInRegion(x, y, z)) g.setBlockData(x, y, z, b.data);
        }
    }

    @EventHandler
    public void loot(ChunkLoadEvent e) {
        if (!e.isNewChunk() || e.getWorld().getEnvironment() != World.Environment.NETHER) return;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Material[] gear = {Material.NETHERITE_SWORD, Material.NETHERITE_AXE, Material.NETHERITE_PICKAXE, Material.MACE,
                Material.NETHERITE_CHESTPLATE, Material.GOLDEN_APPLE, Material.COOKED_BEEF, Material.TOTEM_OF_UNDYING};
        for (var state : e.getChunk().getTileEntities()) {
            if (!(state instanceof org.bukkit.block.Chest chest) || chest.getY() < 0
                    || Math.abs(chest.getX() - X) > W || Math.abs(chest.getZ() - Z) > W) continue;
            for (int i = 0; i < 4; i++) {
                ItemStack it = new ItemStack(gear[r.nextInt(gear.length)]);
                if (it.getType().getMaxDurability() > 0) it.addUnsafeEnchantment(Enchantment.UNBREAKING, 3);
                chest.getBlockInventory().setItem(r.nextInt(27), it);
            }
            if (chest.getX() - X >= 108 && chest.getX() - X <= 229) { // sklad: item frame s ukazkou
                Block front = chest.getBlock().getRelative(org.bukkit.block.BlockFace.SOUTH);
                ItemStack shown = Arrays.stream(chest.getBlockInventory().getContents())
                        .filter(Objects::nonNull).findFirst().map(ItemStack::clone).orElse(null);
                if (shown != null) Bukkit.getScheduler().runTask(plugin, () -> {
                    if (!front.isEmpty()) return;
                    front.getWorld().spawn(front.getLocation(), org.bukkit.entity.ItemFrame.class, f -> {
                        f.setFacingDirection(org.bukkit.block.BlockFace.SOUTH, true);
                        f.setItem(shown);
                        f.setFixed(true);
                    });
                });
            }
        }
    }
}
