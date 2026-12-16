package com.github.alexthe666.alexsmobs.entity;

import com.github.alexthe666.alexsmobs.AlexsMobs;
import com.github.alexthe666.alexsmobs.client.particle.AMParticleRegistry;
import com.github.alexthe666.alexsmobs.config.AMConfig;
import com.github.alexthe666.alexsmobs.entity.ai.CreatureAITargetItems;
import com.github.alexthe666.alexsmobs.entity.ai.TameableAIFollowOwner;
import com.github.alexthe666.alexsmobs.entity.util.Maths;
import com.github.alexthe666.alexsmobs.message.MessageStartDancing;
import com.github.alexthe666.alexsmobs.misc.AMPointOfInterestRegistry;
import com.github.alexthe666.alexsmobs.misc.AMSoundRegistry;
import com.github.alexthe666.alexsmobs.misc.AMTagRegistry;
import com.github.alexthe666.alexsmobs.tileentity.TileEntityLeafcutterAnthill;
import com.google.common.base.Predicates;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.*;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.neoforge.event.EventHooks;

import javax.annotation.Nullable;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Comunidad (16/12): domesticable. Se domestica solo con tomate (etiqueta {@code maned_wolf_tameables}, 1 de cada 3
 * veces); domesticado, la manzana y el tomate le hacen soltar la peste, más larga («pastor»), y solo se los da su
 * dueño, y mientras dura lo cura medio corazón por segundo. El pollo y el conejo crían y, si está domesticado y herido,
 * antes lo curan (como el perro). Órdenes de Alex's Mobs: libre (0), seguir (1) y quieto (2,
 * tumbado). La peste solo arrastra animales sin dueño o del responsable, y {@link #PERMISO_PESTE} (que pone
 * arreglos_comunidad con los terrenos de Open Parties and Claims) puede negar más.
 */
public class EntityManedWolf extends TamableAnimal implements ITargetsDroppedItems, IDancingMob, IFollower {

    /** Si la peste de {@code lobo}, de la que responde {@code responsable} (el dueño si está domesticado; si no, quien
     *  le dio la manzana, o null si la cogió del suelo sin saber de quién), puede arrastrar a {@code animal}. */
    @FunctionalInterface
    public interface PermisoPeste {
        boolean permite(EntityManedWolf lobo, @Nullable UUID responsable, Animal animal);
    }

    public static volatile PermisoPeste PERMISO_PESTE = (lobo, responsable, animal) -> true;

    private static final EntityDataAccessor<Float> EAR_PITCH = SynchedEntityData.defineId(EntityManedWolf.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> EAR_YAW = SynchedEntityData.defineId(EntityManedWolf.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> DANCING = SynchedEntityData.defineId(EntityManedWolf.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> SHAKING_TIME = SynchedEntityData.defineId(EntityManedWolf.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> STENCH_TIME = SynchedEntityData.defineId(EntityManedWolf.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> COMMAND = SynchedEntityData.defineId(EntityManedWolf.class, EntityDataSerializers.INT);
    /** Tumbado: false = alerta (cabeza alta), true = enroscado durmiendo. */
    private static final EntityDataAccessor<Boolean> CURLED = SynchedEntityData.defineId(EntityManedWolf.class, EntityDataSerializers.BOOLEAN);
    /** Lo que coge del suelo: carne de criar y manzana (el tomate no, para no vaciar huertos). */
    private static final Ingredient allFoods = Ingredient.fromValues(Stream.of(new Ingredient.TagValue(AMTagRegistry.MANED_WOLF_BREEDABLES), new Ingredient.TagValue(AMTagRegistry.MANED_WOLF_STENCH_FOODS)));
    private static final Ingredient temptFoods = Ingredient.fromValues(Stream.of(new Ingredient.TagValue(AMTagRegistry.MANED_WOLF_BREEDABLES), new Ingredient.TagValue(AMTagRegistry.MANED_WOLF_STENCH_FOODS), new Ingredient.TagValue(AMTagRegistry.MANED_WOLF_TAMEABLES)));
    public float prevSitProgress;
    public float sitProgress;
    public float prevCurlProgress;
    public float curlProgress;
    private int restPoseTime;
    @Nullable
    private UUID stenchCauser;
    public float prevEarPitch;
    public float prevEarYaw;
    public float prevDanceProgress;
    public float danceProgress;
    public float prevShakeProgress;
    public float shakeProgress;
    private int earCooldown = 0;
    private float targetPitch;
    private float targetYaw;
    private boolean isJukeboxing;
    private BlockPos jukeboxPosition;
    private BlockPos nearestAnthill;

    protected EntityManedWolf(EntityType<? extends TamableAnimal> animal, Level level) {
        super(animal, level);
    }

    public static AttributeSupplier.Builder bakeAttributes() {
        return Monster.createMonsterAttributes().add(Attributes.MAX_HEALTH, 16.0D).add(Attributes.FOLLOW_RANGE, 32.0D).add(Attributes.ATTACK_DAMAGE, 2.0D).add(Attributes.MOVEMENT_SPEED, 0.3F);
    }

    public boolean checkSpawnRules(LevelAccessor worldIn, MobSpawnType spawnReasonIn) {
        return AMEntityRegistry.rollSpawn(AMConfig.manedWolfSpawnRolls, this.getRandom(), spawnReasonIn) && super.checkSpawnRules(worldIn, spawnReasonIn);
    }

    protected void registerGoals() {
        super.registerGoals();
        this.goalSelector.addGoal(0, new FloatGoal(this));
        // si le pegan, huye (PanicGoal va antes y corta LieDownGoal); al pasar el susto se vuelve a tumbar
        this.goalSelector.addGoal(1, new PanicGoal(this, 1.5D));
        this.goalSelector.addGoal(2, new LieDownGoal());
        this.goalSelector.addGoal(3, new BreedGoal(this, 1.0D));
        this.goalSelector.addGoal(4, new TameableAIFollowOwner(this, 1.2D, 6.0F, 2.0F, false));
        this.goalSelector.addGoal(5, new TemptGoal(this, 1.1D, temptFoods, false));
        this.goalSelector.addGoal(6, new RandomStrollGoal(this, 1D, 60));
        this.goalSelector.addGoal(7, new FollowParentGoal(this, 1D));
        this.goalSelector.addGoal(8, new LookAtPlayerGoal(this, Player.class, 6.0F));
        this.goalSelector.addGoal(9, new RandomLookAroundGoal(this));
        this.targetSelector.addGoal(1, new CreatureAITargetItems(this, false, 30));
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(EAR_PITCH, 0F);
        builder.define(EAR_YAW, 0F);
        builder.define(SHAKING_TIME, 0);
        builder.define(STENCH_TIME, 0);
        builder.define(COMMAND, 0);
        builder.define(CURLED, false);
        builder.define(DANCING, false);
    }

    public void addAdditionalSaveData(CompoundTag compound) {
        super.addAdditionalSaveData(compound);
        compound.putInt("ManedWolfCommand", this.getCommand());
    }

    public void readAdditionalSaveData(CompoundTag compound) {
        super.readAdditionalSaveData(compound);
        this.setCommand(compound.getInt("ManedWolfCommand"));
    }

    public int getCommand() {
        return this.entityData.get(COMMAND);
    }

    /** Público: lo usa por reflexión el cuerno de llamada de arreglos_comunidad (1 = seguir). */
    public void setCommand(int command) {
        this.entityData.set(COMMAND, command);
    }

    @Override
    public boolean shouldFollow() {
        return this.getCommand() == 1;
    }

    public boolean isCurled() {
        return this.entityData.get(CURLED);
    }

    public void setCurled(boolean curled) {
        this.entityData.set(CURLED, curled);
    }

    /** Tumbado, se turna entre alerta y enroscado cada 30–90 s; de día (cuando duerme el de verdad) más enroscado. */
    private void tickRestPose() {
        if (--restPoseTime <= 0) {
            float curledChance = this.level().isDay() ? 0.65F : 0.35F;
            this.setCurled(this.random.nextFloat() < curledChance);
            restPoseTime = 600 + this.random.nextInt(1200);
        }
    }

    public int getStenchTime() {
        return this.entityData.get(STENCH_TIME);
    }

    public void setStenchTime(int time) {
        this.entityData.set(STENCH_TIME, time);
    }

    public boolean hasStench() {
        return this.getStenchTime() > 0;
    }

    /** Se sacude unos 5 s; la peste dura lo mismo si es salvaje y 20–25 s si está domesticado («pastor»). */
    private void startStench(@Nullable UUID causer) {
        this.stenchCauser = this.isTame() ? this.getOwnerUUID() : causer;
        this.setShakingTime(100 + random.nextInt(30));
        this.setStenchTime(this.isTame() ? 400 + random.nextInt(100) : this.getShakingTime());
    }

    public float getEarYaw() {
        return entityData.get(EAR_YAW);
    }

    public void setEarYaw(float yaw) {
        entityData.set(EAR_YAW, yaw);
    }

    public float getEarPitch() {
        return entityData.get(EAR_PITCH);
    }

    public void setEarPitch(float pitch) {
        entityData.set(EAR_PITCH, pitch);
    }

    public boolean isDancing() {
        return this.entityData.get(DANCING);
    }

    public void setDancing(boolean dancing) {
        this.entityData.set(DANCING, dancing);
        this.isJukeboxing = dancing;
    }

    protected SoundEvent getAmbientSound() {
        return AMSoundRegistry.MANED_WOLF_IDLE.get();
    }

    protected SoundEvent getHurtSound(DamageSource damageSourceIn) {
        return AMSoundRegistry.MANED_WOLF_HURT.get();
    }

    protected SoundEvent getDeathSound() {
        return AMSoundRegistry.MANED_WOLF_HURT.get();
    }

    private void attractAnimals() {
        if (this.getStenchTime() % 5 == 0) {
            List<Animal> list = this.level().getEntitiesOfClass(Animal.class, this.getBoundingBox().inflate(16, 8, 16));
            for (Animal e : list) {
                // ni las mascotas sentadas ni los animales de otro dueño (mascotas, caballos, llamas)
                if (e instanceof OwnableEntity owned && owned.getOwnerUUID() != null && !owned.getOwnerUUID().equals(stenchCauser)) {
                    continue;
                }
                if(!(e instanceof EntityManedWolf) && !(e instanceof TamableAnimal tamedMob && tamedMob.isInSittingPose()) && PERMISO_PESTE.permite(this, stenchCauser, e)){
                    e.setTarget(null);
                    e.setLastHurtByMob(null);
                    Vec3 vec = LandRandomPos.getPosTowards(e, 20, 7, this.position());
                    if (vec != null) {
                        e.getNavigation().moveTo(vec.x, vec.y, vec.z, 1.5D);
                    }
                }
            }

        }
    }

    private void pollinateAnthill(){
        if(nearestAnthill != null && level().getBlockEntity(nearestAnthill) instanceof TileEntityLeafcutterAnthill){
            if(this.getStenchTime() % 5 == 0){
                this.getNavigation().moveTo(nearestAnthill.getX() + 0.5F, nearestAnthill.getY() + 1F, nearestAnthill.getZ() + 0.5F, 1F);
            }
            if(nearestAnthill.closerToCenterThan(this.position(), 6) && this.getStenchTime() % 20 == 0){
                ((TileEntityLeafcutterAnthill)level().getBlockEntity(nearestAnthill)).growFungus();
            }
        }
    }

    private void findAnthill(){
        if(nearestAnthill == null || !(level().getBlockEntity(nearestAnthill) instanceof TileEntityLeafcutterAnthill)){
            PoiManager pointofinterestmanager = ((ServerLevel) level()).getPoiManager();
            Stream<BlockPos> stream = pointofinterestmanager.findAll((poiTypeHolder -> poiTypeHolder.is(AMPointOfInterestRegistry.LEAFCUTTER_ANT_HILL.getKey())), Predicates.alwaysTrue(), this.blockPosition(), 10, PoiManager.Occupancy.ANY);
            List<BlockPos> listOfHives = stream.collect(Collectors.toList());
            BlockPos nearest = null;
            for (BlockPos pos : listOfHives) {
                if (nearest == null || pos.distSqr(this.blockPosition()) < nearest.distSqr(this.blockPosition())) {
                    nearest = pos;
                }
            }
            nearestAnthill = nearest;
        }
    }
    @Override
    public void setJukeboxPos(BlockPos pos) {
        this.jukeboxPosition = pos;
    }

    public boolean isShaking() {
        return this.getShakingTime() > 0;
    }

    public int getShakingTime() {
        return this.entityData.get(SHAKING_TIME);
    }

    public void setShakingTime(int shaking) {
        this.entityData.set(SHAKING_TIME, shaking);
    }

    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        ItemStack itemstack = player.getItemInHand(hand);
        boolean tame = this.isTame();
        boolean client = this.level().isClientSide;
        // 1. Domesticar: solo con tomate, 1 de cada 3 veces (como el lobo con huesos)
        if (!tame && itemstack.is(AMTagRegistry.MANED_WOLF_TAMEABLES)) {
            ItemStack eaten = itemstack.copyWithCount(1);
            this.usePlayerItem(player, hand, itemstack);
            eatItemEffect(eaten);
            this.gameEvent(GameEvent.EAT);
            if (!client) {
                if (this.random.nextInt(3) == 0 && !EventHooks.onAnimalTame(this, player)) {
                    this.tame(player);
                    this.navigation.stop();
                    this.setTarget(null);
                    this.setCommand(1);
                    this.setOrderedToSit(false);
                    this.setInSittingPose(false);
                    this.level().broadcastEntityEvent(this, (byte) 7);
                } else {
                    this.level().broadcastEntityEvent(this, (byte) 6);
                }
            }
            return InteractionResult.sidedSuccess(client);
        }
        // 2. Peste: manzana; domesticado, también tomate, y solo de manos de su dueño
        boolean stenchFood = itemstack.is(AMTagRegistry.MANED_WOLF_STENCH_FOODS) || (tame && itemstack.is(AMTagRegistry.MANED_WOLF_TAMEABLES));
        // Con la peste en marcha, otra manzana o tomate la vuelve a empezar (antes no la aceptaba: la mano principal
        // no hacía nada, el juego probaba con la otra mano, vacía, y eso cambiaba la orden: se tumbaba)
        if (stenchFood && (!tame || this.isOwnedBy(player)) && this.getMainHandItem().isEmpty()) {
            // Copia antes de gastarla: con la última del montón, la mano queda vacía
            // y en 1.21 ItemParticleOption no admite pilas vacías (crash del cliente).
            ItemStack eaten = itemstack.copyWithCount(1);
            this.usePlayerItem(player, hand, itemstack);
            eatItemEffect(eaten);
            if (!client) {
                startStench(player.getUUID());
            }
            return InteractionResult.SUCCESS;
        }
        // 3. Curar, como el perro: domesticado y herido, el pollo y el conejo lo curan (2 × lo que alimenta) antes que
        //    ponerlo en celo
        if (tame && this.isFood(itemstack) && this.getHealth() < this.getMaxHealth()) {
            ItemStack eaten = itemstack.copyWithCount(1);
            this.usePlayerItem(player, hand, itemstack);
            eatItemEffect(eaten);
            this.gameEvent(GameEvent.EAT);
            net.minecraft.world.food.FoodProperties food = eaten.get(net.minecraft.core.component.DataComponents.FOOD);
            this.heal(2.0F * (food != null ? food.nutrition() : 1.0F));
            return InteractionResult.sidedSuccess(client);
        }
        // 4. Criar: pollo y conejo (Animal.mobInteract)
        InteractionResult type = super.mobInteract(player, hand);
        if (type.consumesAction()) {
            return type;
        }
        // 5. Órdenes del dueño: libre, seguir, quieto
        //    Solo con la mano principal: si lo de la principal no sirve (pollo sin poder criar, por ejemplo), el juego
        //    prueba con la otra mano, y una mano secundaria vacía no debe cambiar la orden.
        if (hand == InteractionHand.MAIN_HAND && tame && this.isOwnedBy(player) && !player.isShiftKeyDown() && !stenchFood && !this.isFood(itemstack)) {
            InteractionResult itemResult = itemstack.interactLivingEntity(player, this, hand);
            if (itemResult.consumesAction()) {
                return itemResult;
            }
            if (!client) {
                int command = (this.getCommand() + 1) % 3;
                this.setCommand(command);
                player.displayClientMessage(Component.translatable("entity.alexsmobs.all.command_" + command, this.getName()), true);
                boolean sit = command == 2;
                this.setOrderedToSit(sit);
                this.setInSittingPose(sit);
                this.navigation.stop();
                this.setJumping(false);
            }
            return InteractionResult.sidedSuccess(client);
        }
        return type;
    }

    /**
     * Tumbarse: en «quieto» y, en «seguir», mientras el dueño no está (desconectado o en otra dimensión), como el perro
     * que espera. En «libre» va a su aire. No es el SitWhenOrderedToGoal de Minecraft: ese tumba a cualquier
     * domesticado sin dueño presente, también en «libre», y lo hace a tirones (empieza y para en cada tick).
     */
    private boolean shouldLieDown() {
        return this.isTame() && !this.isInWaterOrBubble() && (this.isOrderedToSit() || (this.getCommand() == 1 && this.getOwner() == null));
    }

    private class LieDownGoal extends Goal {
        LieDownGoal() {
            this.setFlags(java.util.EnumSet.of(Goal.Flag.JUMP, Goal.Flag.MOVE));
        }

        public boolean canUse() {
            return EntityManedWolf.this.onGround() && shouldLieDown();
        }

        public boolean canContinueToUse() {
            return shouldLieDown();
        }

        public void start() {
            EntityManedWolf.this.getNavigation().stop();
            EntityManedWolf.this.setInSittingPose(true);
            EntityManedWolf.this.setCurled(false);
            restPoseTime = 300 + EntityManedWolf.this.random.nextInt(600);
        }

        public void tick() {
            tickRestPose();
        }

        public void stop() {
            EntityManedWolf.this.setInSittingPose(false);
            EntityManedWolf.this.setCurled(false);
        }
    }

    @Nullable
    public UUID getStenchCauser() {
        return stenchCauser;
    }

    private void eatItemEffect(ItemStack heldItemMainhand) {
        if (heldItemMainhand.isEmpty()) {
            return;
        }
        for (int i = 0; i < 2 + random.nextInt(2); i++) {
            double d2 = this.random.nextGaussian() * 0.02D;
            double d0 = this.random.nextGaussian() * 0.02D;
            double d1 = this.random.nextGaussian() * 0.02D;
            float radius = this.getBbWidth() * 0.65F;
            float angle = (Maths.STARTING_ANGLE * this.yBodyRot);
            double extraX = radius * Mth.sin(Mth.PI + angle);
            double extraZ = radius * Mth.cos(angle);
            ParticleOptions data = new ItemParticleOption(ParticleTypes.ITEM, heldItemMainhand);
            if (heldItemMainhand.getItem() instanceof BlockItem) {
                data = new BlockParticleOption(ParticleTypes.BLOCK, ((BlockItem) heldItemMainhand.getItem()).getBlock().defaultBlockState());
            }
            this.level().addParticle(data, this.getX() + extraX, this.getY() + this.getBbHeight() * 0.6F, this.getZ() + extraZ, d0, d1, d2);
        }
    }

    public void tick() {
        super.tick();
        prevEarPitch = this.getEarPitch();
        prevEarYaw = this.getEarYaw();
        prevDanceProgress = danceProgress;
        prevShakeProgress = shakeProgress;
        prevSitProgress = sitProgress;
        if (this.isInSittingPose() && sitProgress < 5F) {
            sitProgress++;
        }
        if (!this.isInSittingPose() && sitProgress > 0F) {
            sitProgress--;
        }
        prevCurlProgress = curlProgress;
        if (this.isCurled() && curlProgress < 5F) {
            curlProgress += 0.5F;
        }
        if (!this.isCurled() && curlProgress > 0F) {
            curlProgress -= 0.5F;
        }
        if (!this.level().isClientSide && !this.isCurled()) {
            updateEars();
        }
        boolean dance = isDancing();
        if (this.jukeboxPosition == null || !this.jukeboxPosition.closerToCenterThan(this.position(), 15) || !this.level().getBlockState(this.jukeboxPosition).is(Blocks.JUKEBOX)) {
            this.isJukeboxing = false;
            this.setDancing(false);
            this.jukeboxPosition = null;
        }
        if (dance && danceProgress < 5F) {
            danceProgress++;
        }
        if (!dance && danceProgress > 0F) {
            danceProgress--;
        }
        if (this.isShaking() && shakeProgress < 5F) {
            shakeProgress++;
        }
        if (!this.isShaking() && shakeProgress > 0F) {
            shakeProgress--;
        }
        if (this.isShaking() && !this.level().isClientSide) {
            this.setShakingTime(this.getShakingTime() - 1);
        }
        if (this.hasStench()) {
            if (!this.level().isClientSide) {
                this.setStenchTime(this.getStenchTime() - 1);
            }
            if (this.level().isClientSide) {
                double d0 = this.random.nextGaussian() * 0.02D;
                double d1 = 0.05F + this.random.nextGaussian() * 0.02D;
                double d2 = this.random.nextGaussian() * 0.02D;
                this.level().addParticle(AMParticleRegistry.SMELLY.get(), this.getRandomX(0.7F), this.getY(0.6F), this.getRandomZ(0.7F), d0, d1, d2);
            }else{
                attractAnimals();
                // mientras dura la peste (manzana o tomate) se cura medio corazón por segundo
                if (this.getStenchTime() % 20 == 0 && this.getHealth() < this.getMaxHealth()) {
                    this.heal(1.0F);
                }
                findAnthill();
                if(this.nearestAnthill != null){
                    pollinateAnthill();
                }
            }
        }
    }

    private void updateEars() {
        final float pitchDist = Math.abs(targetPitch - this.getEarPitch());
        final float yawDist = Math.abs(targetYaw - this.getEarYaw());
        if (earCooldown <= 0 && this.random.nextInt(30) == 0 && pitchDist <= 0.1F && yawDist <= 0.1F) {
            targetPitch = Mth.clamp(random.nextFloat() * 60F - 30, -30, 30);
            targetYaw = Mth.clamp(random.nextFloat() * 60F - 30, -30, 30);
            earCooldown = 8 + random.nextInt(15);
        }

        if (pitchDist > 0.1F) {
            if (this.getEarPitch() < this.targetPitch) {
                this.setEarPitch(this.getEarPitch() + Math.min(pitchDist, 4F));
            }
            if (this.getEarPitch() > this.targetPitch) {
                this.setEarPitch(this.getEarPitch() - Math.min(pitchDist, 4F));
            }
        }

        if (yawDist > 0.1F) {
            if (this.getEarYaw() < this.targetYaw) {
                this.setEarYaw(this.getEarYaw() + Math.min(yawDist, 4F));
            }
            if (this.getEarYaw() > this.targetYaw) {
                this.setEarYaw(this.getEarYaw() - Math.min(yawDist, 4F));
            }
        }

        if (earCooldown > 0) {
            earCooldown--;
        }
    }

    /** Solo criar: pollo y conejo. */
    public boolean isFood(ItemStack stack) {
        return stack.is(AMTagRegistry.MANED_WOLF_BREEDABLES);
    }

    public void travel(Vec3 vec3d) {
        if (this.isDancing() || danceProgress > 0 || this.isInSittingPose()) {
            if (this.getNavigation().getPath() != null) {
                this.getNavigation().stop();
            }
            vec3d = Vec3.ZERO;
        }
        super.travel(vec3d);
    }

    @Override
    public boolean canTargetItem(ItemStack stack) {
        return allFoods.test(stack) && !this.hasStench() && !this.isInSittingPose() && !this.isOrderedToSit();
    }

    @Override
    public void onGetItem(ItemEntity e) {
        eatItemEffect(e.getItem());
        if (e.getItem().is(AMTagRegistry.MANED_WOLF_STENCH_FOODS)) {
            Entity thrower = e.getOwner();
            startStench(thrower == null ? null : thrower.getUUID());
        }
    }

    @Nullable
    @Override
    public AgeableMob getBreedOffspring(ServerLevel serverWorld, AgeableMob ageableEntity) {
        EntityManedWolf baby = AMEntityRegistry.MANED_WOLF.get().create(serverWorld);
        // las crías de padres domesticados nacen domesticadas y siguiendo al dueño
        if (baby != null && this.isTame() && this.getOwnerUUID() != null) {
            baby.setOwnerUUID(this.getOwnerUUID());
            baby.setTame(true, true);
            baby.setCommand(1);
        }
        return baby;
    }

    @OnlyIn(Dist.CLIENT)
    public void setRecordPlayingNearby(BlockPos pos, boolean isPartying) {
        AlexsMobs.sendMSGToServer(new MessageStartDancing(this.getId(), isPartying, pos));
        this.setDancing(isPartying);
        if (isPartying) {
            this.setJukeboxPos(pos);
        } else {
            this.setJukeboxPos(null);
        }
    }

    public boolean isEnder() {
        String s = ChatFormatting.stripFormatting(this.getName().getString());
        return s != null && (s.toLowerCase().contains("plummet") || s.toLowerCase().contains("ender"));
    }

}
