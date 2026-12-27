package ic2test.cells;

import com.mojang.authlib.GameProfile;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.stats.Stat;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.PlayLevelSoundEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.level.BlockEvent.EntityPlaceEvent;

import static net.minecraft.world.InteractionHand.MAIN_HAND;

/** Exercise the real snapshot transaction, including late rollback after Item.useOn. */
final class NeoTapProbe extends Player {
    private static final BlockPos POS = new BlockPos(7,215,7);
    private final ServerLevel world;
    private final BlockState wet;
    private final ItemStack resin = item("resin");
    private int places, joins, sounds, stats, failures;
    private boolean cancel, nested, reject, entered, swap;

    private NeoTapProbe(ServerLevel world) {
        super(world,new GameProfile(UUID.randomUUID(),"TapProbe"));
        this.world=world;
        setPos(7.5,214,5.5);
        var log=BuiltInRegistries.BLOCK.getOptional(Identifier.parse("ic2:rubber_wood")).orElseThrow();
        wet=log.defaultBlockState().setValue((IntegerProperty)log.getStateDefinition().getProperty("resin"),2);
    }
    private static ItemStack item(String name) {
        return new ItemStack(BuiltInRegistries.ITEM.getOptional(Identifier.parse("ic2:"+name)).orElseThrow());
    }
    @Override public GameType gameMode() { return GameType.SURVIVAL; }
    @Override public void awardStat(Stat<?> stat,int value) { stats+=value; }

    static void verify(ServerLevel level) {
        var test=new NeoTapProbe(level);
        Consumer<EntityPlaceEvent> placement=test::onPlace;
        Consumer<EntityJoinLevelEvent> admission=test::onJoin;
        Consumer<PlayLevelSoundEvent> sound=test::onSound;
        var bus=NeoForge.EVENT_BUS;
        bus.addListener(EntityPlaceEvent.class,placement);
        try {
            bus.addListener(EntityJoinLevelEvent.class,admission);
            try {
                bus.addListener(PlayLevelSoundEvent.class,sound);
                try { test.verify(); }
                finally { bus.unregister(sound); }
            } finally { bus.unregister(admission); }
        } finally { bus.unregister(placement); }
    }

    private InteractionResult tap() {
        var hit=new BlockHitResult(Vec3.atCenterOf(POS),Direction.NORTH,POS,false);
        return getMainHandItem().useOn(new UseOnContext(this,MAIN_HAND,hit));
    }
    private void onPlace(EntityPlaceEvent event) {
        if (event.getEntity()!=this || !event.getPos().equals(POS)) return;
        places++;
        if (swap) setItemInHand(MAIN_HAND,new ItemStack(net.minecraft.world.item.Items.STICK));
        if (nested && !entered) {
            entered=true;
            world.setBlockAndUpdate(POS,wet);
            if (tap().consumesAction()) failures++;
        }
        if (cancel) event.setCanceled(true);
    }
    private void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel()==world && event.getEntity() instanceof ItemEntity item && item.getItem().is(resin.getItem())) {
            joins++;
            if (reject) event.setCanceled(true);
        }
    }
    private void onSound(PlayLevelSoundEvent event) {
        if (event.getLevel()==world && java.util.Set.of("ic2:treetap","minecraft:block.gravel.step","minecraft:item.hoe.till")
                .contains(event.getSound().value().location().toString())) sounds++;
    }
    private java.util.List<ItemEntity> drops() {
        return world.getEntitiesOfClass(ItemEntity.class,new AABB(POS).inflate(3),x->x.getItem().is(resin.getItem()));
    }
    private static int energy(ItemStack tool) {
        return tool.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getIntOr("ic2Charge",0);
    }
    private static void check(boolean ok,String name) {
        if (!ok) throw new AssertionError("Tap "+name);
    }

    private void isolated() throws ReflectiveOperationException {
        var type=net.minecraft.world.level.Level.class;
        var capturing=type.getField("captureBlockSnapshots");
        var restoring=type.getField("restoringBlockSnapshots");
        @SuppressWarnings("unchecked")
        var saved=(java.util.List<net.neoforged.neoforge.common.util.BlockSnapshot>)type.getField("capturedBlockSnapshots").get(world);
        check(!capturing.getBoolean(world) && !restoring.getBoolean(world) && saved.isEmpty(),"initial snapshots");
        world.setBlockAndUpdate(POS,wet);
        setItemInHand(MAIN_HAND,item("treetap"));
        places=joins=stats=sounds=0;
        var other=net.neoforged.neoforge.common.util.BlockSnapshot.create(world.dimension(),world,POS.above());
        try {
            for (var flag:new java.lang.reflect.Field[]{capturing,restoring}) {
                flag.setBoolean(world,true);
                check(tap()==InteractionResult.FAIL && flag.getBoolean(world) && saved.isEmpty(),flag.getName());
                flag.setBoolean(world,false);
            }
            saved.add(other);
            check(tap()==InteractionResult.FAIL && saved.size()==1 && saved.getFirst()==other,"foreign snapshot");
        } finally {
            saved.remove(other);
            capturing.setBoolean(world,false);
            restoring.setBoolean(world,false);
        }
        check(places+joins+stats+sounds==0 && world.getBlockState(POS)==wet,"foreign capture");
    }

    private void mutations(boolean electric) {
        var tool=item(electric?"electric_treetap":"treetap");
        if (electric) CustomData.update(DataComponents.CUSTOM_DATA,tool,t->t.putInt("ic2Charge",60));
        setItemInHand(MAIN_HAND,tool);
        var before=tool.copy();
        world.setBlockAndUpdate(POS,wet);
        cancel=reject=nested=false;
        places=joins=stats=sounds=0;
        swap=true;
        var result=tap();
        swap=false;
        check(result==InteractionResult.FAIL && places==1 && joins+sounds+stats==0 && drops().isEmpty()
                && world.getBlockState(POS)==wet && ItemStack.matches(before,tool)
                && getMainHandItem().is(net.minecraft.world.item.Items.STICK),"changed tool");
        setItemInHand(MAIN_HAND,tool);
        var property=(IntegerProperty)wet.getBlock().getStateDefinition().getProperty("resin");
        var dry=wet.setValue(property,1);
        var observer=POS.east();
        check(world.isEmptyBlock(observer) && !world.getBlockTicks().hasScheduledTick(observer,Blocks.OBSERVER),"observer site");
        try {
            world.setBlockAndUpdate(POS,dry);
            world.setBlockAndUpdate(observer,Blocks.OBSERVER.defaultBlockState()
                    .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING,Direction.WEST));
            for (boolean veto:new boolean[]{true,false}) {
                cancel=veto;
                places=joins=stats=sounds=0;
                // Dedicated, disposable test world only. Seed 0 gives nextInt(5)=0,3 (remove, no resin).
                world.getRandom().setSeed(0);
                result=tap();
                boolean notification=world.getBlockTicks().hasScheduledTick(observer,Blocks.OBSERVER);
                System.out.println("IC2_TAP_DRY electric="+electric+" veto="+veto+" notified="+notification
                        +" places="+places+" stats="+stats+" after="+world.getBlockState(POS));
                check(!result.consumesAction() && notification!=veto && places==1 && joins+sounds+stats==0
                        && drops().isEmpty() && ItemStack.matches(before,tool)
                        && world.getBlockState(POS)==(veto?dry:wet.setValue(property,0)),"dry removal");
            }
        } finally {
            world.setBlockAndUpdate(observer,Blocks.AIR.defaultBlockState());
            world.getBlockTicks().clearArea(new net.minecraft.world.level.levelgen.structure.BoundingBox(observer));
        }
    }

    private void hoe() {
        var pack=item("batpack");
        CustomData.update(DataComponents.CUSTOM_DATA,pack,t->t.putInt("ic2Charge",500));
        setItemSlot(EquipmentSlot.CHEST,pack);
        var tool=item("electric_hoe");
        CustomData.update(DataComponents.CUSTOM_DATA,tool,t->t.putInt("ic2Charge",60));
        setItemInHand(MAIN_HAND,tool);
        var use=new UseOnContext(this,MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(POS),Direction.UP,POS,false));
        try {
            for (var soil:java.util.List.of(Blocks.COARSE_DIRT,Blocks.PODZOL,Blocks.ROOTED_DIRT)) {
                world.setBlockAndUpdate(POS,soil.defaultBlockState());
                places=joins=stats=sounds=0;
                cancel=true;
                check(!tool.useOn(use).consumesAction() && places==1 && sounds==0 && stats==0
                        && world.getBlockState(POS).is(soil) && energy(tool)==60 && energy(pack)==500
                        && world.getEntitiesOfClass(ItemEntity.class,new AABB(POS).inflate(3)).isEmpty(),"canceled hoe "+soil);
            }
            cancel=false;
            places=joins=stats=sounds=0;
            world.setBlockAndUpdate(POS,Blocks.PODZOL.defaultBlockState());
            check(tool.useOn(use).consumesAction() && places==1 && sounds==1 && stats==1
                    && world.getBlockState(POS).is(Blocks.FARMLAND) && energy(tool)+energy(pack)==510,"accepted hoe");
            System.out.println("IC2_HOE_CANCEL_PASS veto=3 accepted=1 initial=560 final=510");
        } finally {
            cancel=false;
            setItemSlot(EquipmentSlot.CHEST,ItemStack.EMPTY);
            setItemInHand(MAIN_HAND,ItemStack.EMPTY);
        }
    }

    private void verify() {
        if (!world.isEmptyBlock(POS) || !drops().isEmpty()) throw new AssertionError("Tap site occupied");
        try {
            try { isolated(); }
            catch (ReflectiveOperationException ex) { throw new AssertionError(ex); }
            mutations(false);
            mutations(true);
            hoe();
            for (boolean electric:new boolean[]{false,true}) for (int step=0;step<5;step++) {
                world.setBlockAndUpdate(POS,wet);
                var tool=item(electric?"electric_treetap":"treetap");
                var pack=ItemStack.EMPTY;
                if (electric) {
                    CustomData.update(DataComponents.CUSTOM_DATA,tool,t->t.putInt("ic2Charge",60));
                    if (step==2) {
                        pack=item("batpack");
                        CustomData.update(DataComponents.CUSTOM_DATA,pack,t->t.putInt("ic2Charge",500));
                    }
                } else if (step==2) tool.setDamageValue(tool.getMaxDamage()-1);
                setItemSlot(EquipmentSlot.CHEST,pack);
                setItemInHand(MAIN_HAND,tool);
                var before=tool.copy();
                var stored=pack.copy();
                cancel=step<3;
                reject=step==3;
                nested=step==1;
                entered=false;
                places=joins=stats=sounds=0;
                var result=tap();
                int count=drops().size();
                boolean intact=ItemStack.matches(before,getMainHandItem()) && ItemStack.matches(stored,getItemBySlot(EquipmentSlot.CHEST));
                boolean charged=electric?energy(getMainHandItem())==10:getMainHandItem().getDamageValue()==1;
                boolean ok=places==1 && sounds==0 && entered==nested && (cancel
                        ? !result.consumesAction() && stats==0 && joins==0 && count==0 && intact && world.getBlockState(POS)==wet
                        : result.consumesAction() && stats==1 && joins>=1 && joins<=3 && count==(reject?0:joins) && charged && world.getBlockState(POS)!=wet);
                System.out.println("IC2_TAP_NEO electric="+electric+" step="+step+" calls="+places+" joined="+joins+" resin="+count
                        +" stats="+stats+" sound="+sounds+" intact="+intact+" EU="+energy(getMainHandItem())+" packEU="+energy(getItemBySlot(EquipmentSlot.CHEST))
                        +" wet="+(world.getBlockState(POS)==wet)+" ok="+ok);
                if (!ok) failures++;
                drops().forEach(ItemEntity::discard);
            }
        } finally {
            drops().forEach(ItemEntity::discard);
            world.setBlockAndUpdate(POS,Blocks.AIR.defaultBlockState());
        }
        if (failures!=0) throw new AssertionError("Tap transactions failed "+failures);
    }
}
