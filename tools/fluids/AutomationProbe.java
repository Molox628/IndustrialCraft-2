package ic2test.cells;

import com.mojang.authlib.GameProfile;
import dev.architectury.event.events.common.InteractionEvent;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Exercise production menu clicks through vanilla interfaces. No production IC2 class or packet is imported. */
final class AutomationProbe {
    private static final Set<String> IDS = Set.of("tank","iron_tank","bronze_tank","steel_tank","iridium_tank",
            "wooden_storage_box","bronze_storage_box","iron_storage_box","steel_storage_box","iridium_storage_box",
            "item_buffer","item_buffer_2","batch_crafter","sorting_machine","fluid_regulator","fluid_distributor",
            "weighted_fluid_distributor","weighted_item_distributor","rci_lzh","rci_rsh",
            "chargepad_batbox","chargepad_cesu","chargepad_mfe","chargepad_mfsu",
            "cesu","mfe","mfsu","lv_transformer","mv_transformer","hv_transformer","ev_transformer");
    private static final BlockPos TARGET = new BlockPos(13,211,11);
    private final ServerLevel level;
    private final Player player;
    private final BaseContainerBlockEntity tile;
    private final AbstractContainerMenu menu;
    private final String id;

    private AutomationProbe(ServerLevel level,String[] row) {
        this.level = level;
        this.id = row[0];
        this.player = new Player(level,new GameProfile(UUID.randomUUID(),"AutomationTest")) {
            @Override public GameType gameMode() { return GameType.SURVIVAL; }
        };
        player.setPos(13.5,210,8.5);
        var block = BuiltInRegistries.BLOCK.getOptional(Identifier.fromNamespaceAndPath("ic2",id)).orElseThrow();
        level.setBlockAndUpdate(TARGET,block.defaultBlockState());
        tile = (BaseContainerBlockEntity)level.getBlockEntity(TARGET);
        menu = tile.createMenu(1,player.getInventory(),player);
        check(menu != null && menu.slots.size() == Integer.parseInt(row[4]),"size");
        check(!menu.clickMenuButton(player,0),"unbound action");
        player.containerMenu = menu;
        check(menu.stillValid(player) && !menu.clickMenuButton(player,999) && !menu.clickMenuButton(player,-1),
                "unexpected event");
        var points = row[5].split(";");
        var physical = new HashSet<Integer>();
        var samples = new HashSet<Integer>();
        var inventory = new HashSet<Integer>();
        for (int i = 0; i < points.length; i++) {
            var slot = menu.getSlot(i);
            var expected = points[i].split(",");
            check(slot.x == Integer.parseInt(expected[0]) && slot.y == Integer.parseInt(expected[1]),"geometry "+i);
            int index = slot.getContainerSlot();
            switch (expected[2]) {
                case "Slot" -> check(slot.container == player.getInventory() && inventory.add(index),"player "+i);
                case "SlotArmor" -> check(slot.container == player.getInventory() && index == i
                        && index >= 36 && index <= 39,"equipment "+i);
                case "SlotInvSlot" -> check(slot.container == tile && physical.add(index),"physical "+i);
                case "SlotHologramSlot" -> check(slot.container != tile && slot.container != player.getInventory()
                        && samples.add(index) && !slot.mayPickup(player) && !slot.mayPlace(new ItemStack(Items.DIAMOND))
                        && !menu.canDragTo(slot) && !menu.canTakeItemForPickAll(new ItemStack(Items.DIAMOND),slot),
                        "ghost "+i);
                default -> throw new AssertionError("Unknown slot type "+points[i]);
            }
        }
        check(inventory.size() == 36,"player inventory");
    }

    static void verify(ServerLevel level) {
        if (!level.isEmptyBlock(TARGET)) throw new AssertionError("Automation menu test area is occupied");
        var remaining = new HashSet<>(IDS);
        try (var reader = new BufferedReader(new InputStreamReader(
                AutomationProbe.class.getResourceAsStream("screens.tsv"),StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null;) {
                var fields = line.split("\t");
                if (!remaining.remove(fields[0])) continue;
                try {
                    new AutomationProbe(level,fields).exercise();
                } finally {
                    if (level.getBlockEntity(TARGET) instanceof BaseContainerBlockEntity tile) tile.clearContent();
                    level.setBlockAndUpdate(TARGET,Blocks.AIR.defaultBlockState());
                }
            }
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        if (!remaining.isEmpty()) throw new AssertionError("Missing automation or transport menus "+remaining);
    }

    private void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(id+" "+message);
    }
    private static Item item(String name) {
        return BuiltInRegistries.ITEM.getOptional(Identifier.fromNamespaceAndPath("ic2",name)).orElseThrow();
    }
    private CompoundTag saved() { return tile.saveCustomOnly(level.registryAccess()); }
    private void shift(int from,int to, Item item,int amount) {
        player.getInventory().clearContent();
        menu.getSlot(from).set(new ItemStack(item,amount));
        check(!menu.quickMoveStack(player,from).isEmpty() && !menu.getSlot(from).hasItem()
                && menu.getSlot(to).getItem().is(item) && menu.getSlot(to).getItem().getCount() == amount,
                "shift insert "+from+" -> "+to+" "+item);
        check(!menu.quickMoveStack(player,to).isEmpty() && !menu.getSlot(to).hasItem()
                && player.getInventory().countItem(item) == amount,"shift return "+item);
        player.getInventory().clearContent();
    }

    private void ghost(int index,int button,int expected) {
        var before = menu.getCarried().copy();
        menu.clicked(index,button,ContainerInput.PICKUP,player);
        check(ItemStack.matches(before,menu.getCarried()) && menu.getSlot(index).getItem().getCount() == expected,
                "cursor changed or wrong sample "+index+" expected "+expected+" got "+menu.getSlot(index).getItem());
        check(tile.isEmpty() && player.getInventory().isEmpty(),"sample became stock");
    }
    private void attemptExtraction(int index) {
        var sample = menu.getSlot(index).getItem().copy();
        check(!sample.isEmpty(),"no sample to test");
        menu.setCarried(ItemStack.EMPTY);
        for (var click : ContainerInput.values()) {
            if (click == ContainerInput.PICKUP) continue;
            menu.clicked(index,0,click,player);
        }
        menu.clicked(index,40,ContainerInput.SWAP,player);
        check(menu.quickMoveStack(player,index).isEmpty() && menu.getSlot(index).remove(1).isEmpty()
                && ItemStack.matches(menu.getSlot(index).getItem(),sample) && menu.getCarried().isEmpty()
                && tile.isEmpty() && player.getInventory().isEmpty(),"extracted sample");
    }

    private void batch() {
        check(menu.quickMoveStack(player,37).isEmpty(),"transferred absent sample");
        menu.setCarried(new ItemStack(Items.OAK_PLANKS,9));
        ghost(37,0,1);
        ghost(40,1,1);
        attemptExtraction(37);
        check(saved().getCompoundOrEmpty("ic2Ghosts").getListOrEmpty("Items").size()==2,"grid persistence");
        menu.getSlot(0).set(new ItemStack(Items.BIRCH_PLANKS,9));
        check(!menu.quickMoveStack(player,0).isEmpty() && !menu.getSlot(0).hasItem()
                && tile.getItem(0).getCount()==5 && tile.getItem(3).getCount()==4,"ingredient balancing");
        check(!menu.quickMoveStack(player,47).isEmpty(),"shift output");
        // Remaining ingredients are redistributed after a shift. All nine must still belong to the player or machine.
        check(player.getInventory().countItem(Items.BIRCH_PLANKS) + tile.countItem(Items.BIRCH_PLANKS)==9,
                "balance changed total");
        check(!menu.getSlot(46).mayPlace(new ItemStack(Items.STICK))
                && menu.getSlot(65).mayPlace(new ItemStack(item("advanced_ejector_upgrade")))
                && !menu.getSlot(65).mayPlace(new ItemStack(item("fluid_ejector_upgrade")))
                && !menu.getSlot(47).mayPlace(new ItemStack(Items.DIAMOND)),"column validation");
        tile.clearContent();
        player.getInventory().clearContent();
        ghost(37,1,0);
        ghost(40,0,0);
        check(saved().getCompoundOrEmpty("ic2Ghosts").getListOrEmpty("Items").isEmpty(),"stale recipe");
    }

    private void sorting() {
        int east = 51 + 35;
        menu.setCarried(new ItemStack(Items.GOLD_INGOT,7));
        ghost(east,0,7);
        ghost(east,1,8);
        ghost(east,0,15);
        attemptExtraction(east);
        ghost(east,1,7);
        menu.setCarried(new ItemStack(Items.IRON_INGOT,11));
        ghost(east,1,11);
        check(menu.getSlot(east).getItem().is(Items.IRON_INGOT),"right-click replacement");
        menu.setCarried(ItemStack.EMPTY);
        check(menu.clickMenuButton(player,5) && saved().getIntOr("ic2Default",-1)==5
                && !menu.clickMenuButton(player,6),"default direction");
        ghost(east,0,0);
        var controls = (WorldlyContainer)tile;
        for (var face : Direction.values()) for (int slot : controls.getSlotsForFace(face))
            check(slot >= 0 && slot < 11,"automation reached a filter or transformer");
        check(!menu.getSlot(36).mayPlace(new ItemStack(Items.REDSTONE))
                && menu.getSlot(37).mayPlace(new ItemStack(item("transformer_upgrade")))
                && !menu.getSlot(37).mayPlace(new ItemStack(item("overclocker_upgrade"))),"upgrade policy");
        shift(0,40,Items.DIAMOND,11);
    }

    private void weighted() {
        check(tile.getBlockState().getValue(BlockStateProperties.FACING) == Direction.NORTH,"default facing");
        check(!menu.clickMenuButton(player,1) && !menu.clickMenuButton(player,30),"intake was selectable");
        check(menu.clickMenuButton(player,4) && menu.clickMenuButton(player,27)
                && Arrays.equals(saved().getIntArray("ic2Priority").orElseThrow(),new int[]{5,4}),"compact priorities");
        check(menu.clickMenuButton(player,0)
                && Arrays.equals(saved().getIntArray("ic2Priority").orElseThrow(),new int[]{1,4}),"replace priority");
        check(menu.clickMenuButton(player,0)
                && Arrays.equals(saved().getIntArray("ic2Priority").orElseThrow(),new int[]{4}),"remove priority");
    }

    private void buffer(int first, int module, int count, Item upgrade) {
        int from = first == 36 ? 0 : 13;
        shift(from,first,upgrade,2); // Ordinary stock takes precedence over internal modules in ContainerBase.
        for (int i = 0; i < count; i++) menu.getSlot(first+i).set(new ItemStack(Items.DIRT,64));
        shift(from,module,upgrade,2);
        tile.clearContent();
    }

    private void power() {
        boolean transformer = id.endsWith("_transformer"), pad = id.startsWith("chargepad_");
        int cycles = transformer ? 3 : pad ? 2 : 7;
        for (int i = 1; i <= cycles; i++) {
            int expected = i % cycles;
            check(menu.clickMenuButton(player,transformer ? expected : 0)
                    && saved().getIntOr("ic2Mode",-1)==expected,"saved mode "+expected);
        }
        check(!menu.clickMenuButton(player,transformer ? 3 : 1),"unknown mode");
        menu.getSlot(0).set(new ItemStack(Items.DIAMOND,3));
        check(menu.quickMoveStack(player,0).isEmpty() && menu.getSlot(0).getItem().getCount()==3,
                "unexpected inventory shuffle");
        player.getInventory().clearContent();
        if (transformer) return;
        int charge = pad ? 36 : 40;
        check(!menu.getSlot(charge).mayPlace(new ItemStack(Items.REDSTONE))
                && !menu.getSlot(charge+1).mayPlace(new ItemStack(item("re_battery"))),"wrong electrical direction");
        shift(0,charge,item("re_battery"),1);
        shift(0,charge+1,Items.REDSTONE,3);
        if (!pad) {
            check(menu.getSlot(36).mayPlace(new ItemStack(Items.DIAMOND_BOOTS))
                    && !menu.getSlot(39).mayPlace(new ItemStack(Items.DIAMOND_BOOTS)),"inverted armor");
            menu.getSlot(0).set(new ItemStack(Items.DIAMOND_BOOTS));
            menu.clicked(0,0,ContainerInput.PICKUP,player);
            menu.clicked(36,0,ContainerInput.PICKUP,player);
            check(menu.getCarried().isEmpty() && player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.FEET)
                    .is(Items.DIAMOND_BOOTS),"armor not equipped");
            menu.clicked(36,0,ContainerInput.PICKUP,player);
            menu.clicked(0,0,ContainerInput.PICKUP,player);
            check(menu.getCarried().isEmpty() && menu.getSlot(0).hasItem()
                    && !menu.getSlot(36).hasItem(),"armor did not return");
            player.getInventory().clearContent();
        }
    }

    static void storage(ServerLevel level) {
        var test = new StorageTest(level);
        test.defaults();
        test.box("wooden_storage_box", 27);
        test.box("bronze_storage_box", 45);
        test.box("iron_storage_box", 45);
        test.box("steel_storage_box", 63);
        test.box("iridium_storage_box", 126);
        test.patterns();
        test.harvest("macerator", "machine", Direction.NORTH);
        test.harvest("mv_transformer", "machine", Direction.NORTH);
        test.harvest("lv_transformer", "lv_transformer", Direction.NORTH);
        test.harvest("geo_generator", "generator", Direction.UP);
        test.harvest("iron_furnace", "iron_furnace", Direction.EAST);
        test.harvest("chargepad_mfe", "chargepad_mfe", Direction.UP);
        test.harvest("terraformer", "advanced_machine", Direction.NORTH);
        test.offhand();
        test.energyDrops("mfe", "machine");
        test.energyDrops("mfsu", "advanced_machine");
        test.energyDrops("cesu", "cesu");
        test.retainedEnergy();
        test.padContacts();
    }

    /** Exercise real block removal, loot and item placement in a disposable test chunk. */
    private static final class StorageTest {
        private final ServerLevel level;
        private final CargoIntegrityProbe.Actor player;
        private final AABB area = new AABB(TARGET).inflate(1);
        private String id;

        StorageTest(ServerLevel level) {
            this.level = level;
            player = new CargoIntegrityProbe.Actor(level, "StorageTest");
            player.setPos(13.5, 210, 8.5);
        }

        private void require(boolean ok, String message) {
            if (!ok) throw new AssertionError(id + " " + message);
        }

        void defaults() {
            int machines = 0;
            try (var rows = new BufferedReader(new InputStreamReader(
                    AutomationProbe.class.getResourceAsStream("harvest.tsv"), StandardCharsets.UTF_8))) {
                rows.readLine();
                for (String line; (line = rows.readLine()) != null;) {
                    var fields = line.split("\t");
                    id = fields[0].equals("scanner") ? "scanner_machine" : fields[0];
                    if (Set.of("invalid","barrel","wall","cable","splitter_cable","detector_cable","crop",
                            "fluid_pipe","luminator_flat","creative_generator").contains(id)) continue;
                    var entry = item(id);
                    require(new ItemStack(entry).get(DataComponents.RARITY) == Rarity.valueOf(fields[5]), "rarity");
                    if (fields[2].equals("None")) continue; // Explosives have a separate interaction.
                    var state = ((BlockItem)entry).getBlock().defaultBlockState();
                    require(ic2.port.materials.WrenchItem.targetable(state), "not targetable");
                    var supported = Set.of(fields[4].split(","));
                    for (var side : Direction.values()) {
                        boolean valid = Boolean.parseBoolean(fields[3]) && supported.contains(side.name())
                                && state.getValueOrElse(BlockStateProperties.FACING, null) != side
                                && state.getValueOrElse(BlockStateProperties.HORIZONTAL_FACING, null) != side
                                && state.getValueOrElse(BlockStateProperties.FACING_HOPPER, null) != side;
                        require(ic2.port.materials.WrenchItem.accepts(state, side) == valid, "rotation " + side);
                    }
                    String expected = switch (fields[1]) {
                        case "Machine" -> "machine";
                        case "AdvMachine" -> "advanced_machine";
                        case "Generator" -> "generator";
                        case "Self" -> id;
                        default -> throw new AssertionError(line);
                    };
                    var mined = net.minecraft.world.level.block.Block.getDrops(state,level,TARGET,null,player,
                            new ItemStack(Items.DIAMOND_PICKAXE));
                    require(mined.size()==1 && mined.getFirst().is(item(expected)) && mined.getFirst().getCount()==1,
                            "default drop " + mined + " expected " + expected);
                    if (!id.endsWith("_storage_box") && !id.endsWith("_tank"))
                        require(net.minecraft.world.level.block.Block.getDrops(state,level,TARGET,null,player,
                                ItemStack.EMPTY).isEmpty(), "bare hand returned a machine or casing");
                    if (!id.equals(expected)) {
                        var precise = net.minecraft.world.level.block.Block.getDrops(state,level,TARGET,null,player,
                                new ItemStack(item("wrench_new")));
                        require(precise.size()==1 && precise.getFirst().is(entry), "precision drop");
                    }
                    machines++;
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            require(machines == 102, "machine count " + machines);
            System.out.println("IC2_MACHINE_DEFAULTS_PASS " + machines);
        }

        private BaseContainerBlockEntity start(String name) {
            id = name;
            require(level.isEmptyBlock(TARGET) && drops().isEmpty(), "storage test site occupied");
            var block = BuiltInRegistries.BLOCK.getOptional(Identifier.fromNamespaceAndPath("ic2", id)).orElseThrow();
            level.setBlockAndUpdate(TARGET, block.defaultBlockState());
            return (BaseContainerBlockEntity)level.getBlockEntity(TARGET);
        }

        private java.util.List<ItemEntity> drops() {
            return level.getEntitiesOfClass(ItemEntity.class, area, e -> !e.isRemoved());
        }

        private void wrench(Direction side) {
            var tool = new ItemStack(item("wrench"));
            player.setItemInHand(InteractionHand.MAIN_HAND, tool);
            require(InteractionEvent.RIGHT_CLICK_BLOCK.invoker()
                    .click(player, InteractionHand.MAIN_HAND, TARGET, side).isTrue()
                    && level.isEmptyBlock(TARGET) && tool.getDamageValue() == 10, "wrench removal");
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        }

        private ItemStack take(String name) {
            var entity = drops().stream().filter(e -> e.getItem().is(item(name))).findFirst()
                    .orElseThrow(() -> new AssertionError(id + " missing " + name));
            var stack = entity.getItem();
            require(stack.getCount() == 1, "duplicate " + name);
            var ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
            var nbt = ItemStack.CODEC.encodeStart(ops, stack).getOrThrow();
            entity.discard();
            return ItemStack.CODEC.parse(ops, nbt).getOrThrow();
        }

        private BaseContainerBlockEntity place(ItemStack box) {
            player.setItemInHand(InteractionHand.MAIN_HAND, box);
            var hit = new BlockHitResult(Vec3.atCenterOf(TARGET), Direction.UP, TARGET, false);
            var context = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, box, hit);
            require(((BlockItem)box.getItem()).place(context).consumesAction()
                    && player.getInventory().isEmpty(), "placement must consume the block item");
            return (BaseContainerBlockEntity)level.getBlockEntity(TARGET);
        }

        void retainedEnergy() {
            var malformed = new ItemStack(item("mfe"));
            CustomData.update(DataComponents.CUSTOM_DATA, malformed, tag -> tag.putLong("ic2StoredEu", 4294968296L));
            require(ic2.port.energy.StorageSlots.retainedExact(malformed, 4000000) == 0, "wrapped energy");
            var tested = new HashSet<String>();
            try (var rows = new BufferedReader(new InputStreamReader(
                    AutomationProbe.class.getResourceAsStream("retained.tsv"), StandardCharsets.UTF_8))) {
                require("block\twrench\tstart\tdrop\teu".equals(rows.readLine()), "retention header");
                for (String line; (line = rows.readLine()) != null;) {
                    var fields = line.split("\t");
                    id = fields[0];
                    boolean useWrench = Boolean.parseBoolean(fields[1]);
                    double initial = Double.parseDouble(fields[2]), expected = Double.parseDouble(fields[4]);
                    require(tested.add(id + "/" + useWrench + "/" + initial), "duplicate " + line);
                    require(level.isEmptyBlock(TARGET) && drops().isEmpty(), "unclean retention site");
                    var input = new ItemStack(item(id));
                    CustomData.update(DataComponents.CUSTOM_DATA, input, tag -> {
                        // Whole EU must still load from pre-fraction items.
                        tag.putInt("ic2StoredEu", (int)initial);
                        if (initial != (int)initial) tag.putDouble("ic2StoredEuFraction", initial - (int)initial);
                    });
                    var tile = reloadEnergy(input, initial);
                    var output = removeEnergy(tile, useWrench, expected);
                    if (expected == 0) continue; // MFE/MFSU casings cannot be placed as storage.
                    tile = reloadEnergy(output, expected);
                    if (initial == 1001) {
                        output = removeEnergy(tile, true, 640.6400000000001);
                        reloadEnergy(output, 640.6400000000001);
                    }
                    level.setBlockAndUpdate(TARGET, Blocks.AIR.defaultBlockState());
                }
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            }
            require(tested.size() == 90 && drops().isEmpty(), "retention cases or stray drops");
            System.out.println("IC2_FRACTIONAL_STORAGE_PASS " + tested.size());
        }

        void padContacts() {
            var alice = new CargoIntegrityProbe.Actor(level, "PadAlice");
            var bob = new CargoIntegrityProbe.Actor(level, "PadBob");
            var pad = start("chargepad_batbox");
            try {
                var data = new CompoundTag();
                data.putInt("ic2Energy", 77);
                pad.loadCustomOnly(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), data));
                for (var actor : java.util.List.of(alice, bob)) {
                    actor.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item("re_battery")));
                }
                // Leave before the first tick. Only the last contact gets two 32 EU packets.
                touchPad(alice);
                touchPad(bob);
                for (int window = 0; window < 2; window++) {
                    padWindow(pad.getType());
                    checkEnergy(pad.saveCustomOnly(level.registryAccess()), "ic2Energy", 13);
                    require(customInt(alice.getMainHandItem(), "ic2Charge") == 0
                            && customInt(bob.getMainHandItem(), "ic2Charge") == 64,
                            "last contact or repeated charge in window " + window);
                }
                // Reverse contact order. Only 13 EU remain.
                touchPad(bob);
                touchPad(alice);
                padWindow(pad.getType());
                checkEnergy(pad.saveCustomOnly(level.registryAccess()), "ic2Energy", 0);
                require(customInt(alice.getMainHandItem(), "ic2Charge") == 13
                        && customInt(bob.getMainHandItem(), "ic2Charge") == 64, "reversed contacts or overdraft");
            } finally {
                level.removeBlock(TARGET, false);
            }
        }

        private void touchPad(Player actor) {
            var top = Vec3.atBottomCenterOf(TARGET).add(0, 15.0 / 16, 0);
            actor.setPos(top);
            require(level.noCollision(actor, actor.getBoundingBox()), "blocked pad");
            actor.applyEffectsFromBlocks(top.add(0, .25, 0), top);
            actor.setPos(top.add(0, 2, 0));
        }

        private <T extends BlockEntity> void padWindow(BlockEntityType<T> type) {
            // Two server ticker calls cover one charging interval for either initial phase.
            for (int tick = 0; tick < 2; tick++) {
                var state = level.getBlockState(TARGET);
                state.getTicker(level, type).tick(level, TARGET, state, type.getBlockEntity(level, TARGET));
            }
        }

        private void checkEnergy(CompoundTag data, String key, double expected) {
            double fraction = data.getDoubleOr(key + "Fraction", 0);
            require(data.getIntOr(key, 0) == (int)expected && fraction >= 0 && fraction < 1
                    && (int)expected + fraction == expected, key + " expected " + expected + " in " + data);
        }

        private BaseContainerBlockEntity reloadEnergy(ItemStack stack, double expected) {
            var placed = place(stack);
            require(placed.isEmpty(), "placement generated inventory");
            var data = placed.saveCustomOnly(level.registryAccess());
            checkEnergy(data, "ic2Energy", expected);
            level.setBlockAndUpdate(TARGET, Blocks.AIR.defaultBlockState());
            var fresh = start(id);
            fresh.loadCustomOnly(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), data));
            checkEnergy(fresh.saveCustomOnly(level.registryAccess()), "ic2Energy", expected);
            return fresh;
        }

        private ItemStack removeEnergy(BaseContainerBlockEntity tile, boolean useWrench, double expected) {
            if (useWrench) {
                var state = tile.getBlockState();
                wrench(state.getValueOrElse(BlockStateProperties.FACING,
                        state.getValueOrElse(BlockStateProperties.FACING_HOPPER,
                                state.getValueOrElse(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH))));
            } else mine(Items.DIAMOND_PICKAXE);
            require(drops().size() == 1, "energy removal must produce exactly one drop");
            var drop = take(useWrench ? id : switch (id) {
                case "mfe" -> "machine";
                case "mfsu" -> "advanced_machine";
                default -> id;
            });
            checkEnergy(drop.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag(), "ic2StoredEu", expected);
            return drop;
        }

        void offhand() {
            for (String id : new String[]{"reactor_redstone_port", "macerator"}) {
                var block = BuiltInRegistries.BLOCK.getOptional(Identifier.fromNamespaceAndPath("ic2", id)).orElseThrow();
                level.setBlockAndUpdate(TARGET, block.defaultBlockState());
                var pick = new ItemStack(Items.DIAMOND_PICKAXE);
                var tool = new ItemStack(item("wrench"));
                player.setItemInHand(InteractionHand.MAIN_HAND, pick);
                player.setItemInHand(InteractionHand.OFF_HAND, tool);
                require(InteractionEvent.RIGHT_CLICK_BLOCK.invoker()
                        .click(player, InteractionHand.OFF_HAND, TARGET, Direction.NORTH).isTrue()
                        && level.isEmptyBlock(TARGET) && tool.getDamageValue() == 10 && pick.getDamageValue() == 0
                        && drops().size() == 1 && take(id).getCount() == 1, "offhand " + id);
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
            }
        }

        private void mine(Item tool) {
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(tool));
            var held = player.getMainHandItem();
            if (tool == item("wrench_new"))
                require(held.getDestroySpeed(level.getBlockState(TARGET)) == 6, "precision speed");
            require(player.gameMode.destroyBlock(TARGET) && level.isEmptyBlock(TARGET), "mining with " + tool);
            if (tool == item("wrench_new")) require(held.getDamageValue() == 1, "precision wear");
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        }

        // TeBlock.DefaultDrop; ItemToolWrench falls back to removal on an unchanged or invalid side.
        void harvest(String name, String ordinary, Direction removalSide) {
            start(name);
            mine(Items.DIAMOND_PICKAXE);
            require(drops().size() == 1 && ItemStack.matches(take(ordinary), new ItemStack(item(ordinary))),
                    "ordinary mining must drop one " + ordinary);
            start(name);
            wrench(removalSide);
            require(drops().size() == 1 && ItemStack.matches(take(name), new ItemStack(item(name))),
                    "wrench must return one machine");
        }

        private boolean clickEast() {
            return InteractionEvent.RIGHT_CLICK_BLOCK.invoker()
                    .click(player, InteractionHand.MAIN_HAND, TARGET, Direction.EAST).isTrue();
        }

        private static int customInt(ItemStack stack, String key) {
            return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getIntOr(key, 0);
        }

        // TileEntityElectricBlock.adjustDrop retains 80% only for a wrench or DefaultDrop.Self.
        void energyDrops(String name, String ordinary) {
            var tile = start(name);
            var data = new CompoundTag();
            data.putInt("ic2Energy", 1000);
            data.putInt("ic2Mode", 1);
            tile.loadCustomOnly(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), data));
            var battery = new ItemStack(item("re_battery"));
            battery.set(DataComponents.CUSTOM_NAME, Component.literal("Test cell"));
            tile.setItem(0, battery.copy());
            var viewer = new CargoIntegrityProbe.Actor(level, "PowerViewer");
            viewer.setPos(13.5, 210, 8.5);
            var old = tile.createMenu(1, viewer.getInventory(), viewer);
            viewer.containerMenu = old;
            require(old.stillValid(viewer) && ItemStack.matches(old.getSlot(40).getItem(), battery), "live socket");

            var tool = new ItemStack(item("electric_wrench"));
            CustomData.update(DataComponents.CUSTOM_DATA, tool, tag -> tag.putInt("ic2Charge", 1099));
            player.setItemInHand(InteractionHand.MAIN_HAND, tool);
            require(clickEast() && tile.getBlockState().getValue(BlockStateProperties.FACING) == Direction.EAST
                    && customInt(tool, "ic2Charge") == 999, "100 EU rotation");
            require(!clickEast() && level.getBlockEntity(TARGET) == tile && old.stillValid(viewer)
                    && customInt(tool, "ic2Charge") == 999 && drops().isEmpty(), "undercharged removal");
            CustomData.update(DataComponents.CUSTOM_DATA, tool, tag -> tag.putInt("ic2Charge", 1000));
            require(clickEast() && level.isEmptyBlock(TARGET) && !tool.isEmpty() && customInt(tool, "ic2Charge") == 0,
                    "exact 1000 EU removal");
            require(!clickEast() && drops().size() == 2 && ItemStack.matches(take("re_battery"), battery),
                    "duplicate removal or socket loss");
            require(!old.stillValid(viewer) && old.quickMoveStack(viewer, 40).isEmpty()
                    && viewer.getInventory().isEmpty(), "withdrawal from stale socket");
            viewer.containerMenu = viewer.inventoryMenu;
            old.removed(viewer);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);

            for (int retained : new int[]{800, 640}) {
                var drop = take(name);
                require(customInt(drop, "ic2StoredEu") == retained && drops().isEmpty(), "drop EU " + retained);
                var placed = place(drop);
                var saved = placed.saveCustomOnly(level.registryAccess());
                require(placed.isEmpty() && saved.getIntOr("ic2Energy", -1) == retained
                        && saved.getIntOr("ic2Mode", -1) == 0, "placed EU, inventory or mode " + retained);
                if (retained == 800) mine(item("wrench_new"));
                else {
                    placed.setItem(0, battery.copy());
                    mine(Items.DIAMOND_PICKAXE);
                }
            }
            require(drops().size() == 2 && ItemStack.matches(take("re_battery"), battery),
                    "ordinary mining socket count");
            var result = take(ordinary);
            require(name.equals(ordinary) ? customInt(result, "ic2StoredEu") == 512
                    : ItemStack.matches(result, new ItemStack(item(ordinary))), "ordinary drop or retained EU");
            require(drops().isEmpty() && player.getInventory().isEmpty(), "unexpected leftovers");
        }

        // TileEntityStorageBox.adjustDrop/onPlaced carry the inventory, getAuxDrops is empty.
        void box(String name, int size) {
            var tile = start(name);
            require(tile.getContainerSize() == size, "storage capacity");
            require(tile.getBlockState().getSounds().orElseThrow() == (size == 27 ? BlockSoundSets.WOOD : BlockSoundSets.METAL), "material sound");
            var first = new ItemStack(Items.DIAMOND, 3);
            var last = new ItemStack(Items.AMETHYST_SHARD, 17);
            last.set(DataComponents.CUSTOM_NAME, Component.literal("Storage slot " + (size - 1)));
            tile.setItem(0, first.copy());
            tile.setItem(size - 1, last.copy());
            for (boolean useWrench : new boolean[]{false, true}) {
                var old = tile.createMenu(1, player.getInventory(), player);
                player.containerMenu = old;
                require(old.stillValid(player), "initial menu");
                if (useWrench) wrench(Direction.NORTH);
                else require(level.destroyBlock(TARGET, true), "normal removal");
                require(drops().size() == 1, "expected only a packed box, got " + drops().size() + " drops");
                var packed = take(id);
                require(packed.get(DataComponents.RARITY) == (size == 126 ? Rarity.EPIC
                        : size == 63 ? Rarity.UNCOMMON : Rarity.COMMON), "storage rarity");
                require(packed.getMaxStackSize() == 1 && packed.has(DataComponents.CONTAINER), "missing packed contents");
                require(!old.stillValid(player) && old.quickMoveStack(player, 0).isEmpty()
                        && player.getInventory().isEmpty(), "withdrawal from removed box");
                var stale = (WorldlyContainer)tile;
                require(!stale.canPlaceItemThroughFace(1, first, Direction.UP)
                        && !stale.canTakeItemThroughFace(0, first, Direction.DOWN), "removed box automation");
                player.containerMenu = player.inventoryMenu;
                old.removed(player);
                var placed = place(packed.copy());
                require(placed != null && placed != tile && placed.getContainerSize() == size, "replacement inventory");
                var sided = (WorldlyContainer)placed;
                require(placed.canPlaceItem(1, new ItemStack(item(id))) && !placed.canPlaceItem(1, packed)
                        && !sided.canPlaceItemThroughFace(1, packed, Direction.UP), "nested storage");
                for (int i = 0; i < size; i++) {
                    var expected = i == 0 ? first : i == size - 1 ? last : ItemStack.EMPTY;
                    require(ItemStack.matches(expected, placed.getItem(i)), "changed contents at slot " + i);
                }
                require(drops().isEmpty(), "loose items after placing box");
                tile = placed;
            }
            tile.clearContent();
            level.setBlockAndUpdate(TARGET, Blocks.AIR.defaultBlockState());
        }

        void patterns() {
            var tile = start("pattern_storage");
            var patterns = new ListTag();
            patterns.add(StringTag.valueOf("minecraft:diamond"));
            patterns.add(StringTag.valueOf("minecraft:stone"));
            var data = new CompoundTag();
            data.put("patterns", patterns.copy());
            tile.loadCustomOnly(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), data));
            var disk = new ItemStack(item("crystal_memory"));
            CustomData.update(DataComponents.CUSTOM_DATA, disk, t -> t.putString("ic2Pattern", "minecraft:gold_ingot"));
            tile.setItem(2, disk.copy());
            wrench(tile.getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING));
            require(drops().size() == 2 && ItemStack.matches(take("crystal_memory"), disk), "lost or duplicated disk");
            var packed = take(id);
            require(patterns.equals(packed.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                    .copyTag().getListOrEmpty("ic2Patterns")), "pattern drop");
            var restored = place(packed);
            require(restored.isEmpty() && patterns.equals(restored.saveCustomOnly(level.registryAccess())
                    .getListOrEmpty("patterns")), "pattern restore or second disk");
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item("wrench_new")));
            require(player.gameMode.destroyBlock(TARGET) && drops().size() == 1, "precision mining");
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            restored = place(take(id));
            require(patterns.equals(restored.saveCustomOnly(level.registryAccess())
                    .getListOrEmpty("patterns")), "precision pattern restore");
            require(level.destroyBlock(TARGET, true) && drops().size() == 1
                    && !take("advanced_machine").has(DataComponents.CUSTOM_DATA), "ordinary pattern storage drop");
        }
    }

    private void exercise() {
        switch (id) {
            case "chargepad_batbox","chargepad_cesu","chargepad_mfe","chargepad_mfsu",
                    "cesu","mfe","mfsu","lv_transformer","mv_transformer","hv_transformer","ev_transformer" -> power();
            case "batch_crafter" -> batch();
            case "sorting_machine" -> sorting();
            case "weighted_item_distributor" -> { weighted(); shift(0,36,Items.APPLE,9); }
            case "weighted_fluid_distributor" -> { weighted(); shift(0,36,item("fluid_cell"),7); }
            case "fluid_distributor" -> {
                shift(0,36,Items.BUCKET,2);
                check(menu.clickMenuButton(player,0) && saved().getBooleanOr("ic2Mode",false)
                        && !menu.clickMenuButton(player,1),"concentration mode");
            }
            case "fluid_regulator" -> {
                shift(0,37,item("water_cell"),3);
                shift(0,36,Items.REDSTONE,6);
                for (int button : new int[]{0,0,4,4,1,2,3,8}) check(menu.clickMenuButton(player,button),"rate button");
                check(saved().getIntOr("ic2Rate",-1)==111 && saved().getBooleanOr("ic2Mode",false)
                        && menu.clickMenuButton(player,9) && !saved().getBooleanOr("ic2Mode",true)
                        && !menu.clickMenuButton(player,10),"regulator boundaries");
            }
            case "item_buffer" -> {
                shift(0,36,Items.CARROT,11);
                buffer(36,84,48,item("advanced_ejector_upgrade"));
                check(!menu.getSlot(84).mayPlace(new ItemStack(item("pulling_upgrade"))),"large buffer pull");
            }
            case "item_buffer_2" -> {
                shift(13,4,Items.DIAMOND,9);
                buffer(4,0,9,item("advanced_pulling_upgrade"));
            }
            case "rci_lzh", "rci_rsh" -> {
                boolean rsh = id.equals("rci_rsh");
                var coolant = rsh ? Items.REDSTONE_BLOCK : Items.LAPIS_BLOCK;
                var wrong = rsh ? Items.LAPIS_BLOCK : Items.REDSTONE_BLOCK;
                shift(13,4,coolant,3);
                shift(13,0,item("advanced_pulling_upgrade"),2);
                shift(13,0,item("pulling_upgrade"),1);
                check(!menu.getSlot(0).mayPlace(new ItemStack(item("ejector_upgrade")))
                        && !menu.getSlot(1).mayPlace(new ItemStack(item("fluid_pulling_upgrade")))
                        && !menu.getSlot(4).mayPlace(new ItemStack(wrong)),"injector role");
                var transport = (WorldlyContainer)tile;
                for (var face : Direction.values()) {
                    int[] inputs = transport.getSlotsForFace(face);
                    check(inputs.length == 9 && Arrays.stream(inputs).distinct().count() == 9,"input count");
                    for (int index : inputs) {
                        var stack = new ItemStack(coolant);
                        check(index >= 0 && index < 9 && transport.canPlaceItemThroughFace(index,stack,face)
                                && !transport.canTakeItemThroughFace(index,stack,face),"sided coolant");
                    }
                    check(!transport.canPlaceItemThroughFace(9,new ItemStack(item("pulling_upgrade")),face)
                            && !transport.canPlaceItemThroughFace(13,new ItemStack(Items.REDSTONE),face),
                            "automated upgrade or internal discharge");
                }
                menu.getSlot(13).set(new ItemStack(Items.REDSTONE,9));
                check(menu.quickMoveStack(player,13).isEmpty() && tile.isEmpty()
                        && player.getInventory().countItem(Items.REDSTONE)==9,"hidden discharge reached by shift");
                player.getInventory().clearContent();
            }
            case "tank" -> {
                shift(4,0,item("fluid_pulling_upgrade"),2);
                check(!menu.getSlot(0).mayPlace(new ItemStack(item("pulling_upgrade"))),"item module in tank");
            }
            default -> {
                int stock = menu.slots.size()-36;
                if (stock == 0) {
                    menu.getSlot(0).set(new ItemStack(Items.DIAMOND,3));
                    check(menu.quickMoveStack(player,0).isEmpty() && player.getInventory().countItem(Items.DIAMOND)==3,
                            "item lost in portable tank");
                } else shift(stock,0,Items.DIAMOND,16);
            }
        }
        menu.getSlot(0).set(new ItemStack(Items.DIAMOND,3));
        player.setPos(90,210,90);
        menu.clicked(0,0,ContainerInput.PICKUP,player);
        check(menu.getCarried().isEmpty() && menu.getSlot(0).getItem().getCount()==3,"remote inventory click");
        check(!menu.stillValid(player) && !menu.clickMenuButton(player,0) && menu.quickMoveStack(player,0).isEmpty(),
                "remote operation");
        player.containerMenu = player.inventoryMenu;
        menu.removed(player);
    }
}
