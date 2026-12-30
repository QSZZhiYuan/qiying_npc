package cn.qszzhiyuan.qiying_npc;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.renderer.layer.ItemArmorGeoLayer;

/** Feed the animated player skeleton to the same armor layer used by humanoid mobs. */
final class NpcArmor extends ItemArmorGeoLayer<CustomNpc>
        implements RenderLayerParent<CustomNpc,HumanoidModel<CustomNpc>> {
    // Arcana normally applies this tag in a player-only render event.
    private static final TagKey<Item> HIDES_SKIN=TagKey.create(Registries.ITEM,
        ResourceLocation.fromNamespaceAndPath("arcana","hides_skin_layers"));
    private final Rig model;
    private final HumanoidArmorLayer<CustomNpc,HumanoidModel<CustomNpc>,HumanoidModel<CustomNpc>> armor;

    NpcArmor(NpcClient.Renderer renderer,EntityRendererProvider.Context ctx) {
        super(renderer);
        model=new Rig(ctx.bakeLayer(ModelLayers.PLAYER));
        armor=new HumanoidArmorLayer<>(this,
            new HumanoidModel<>(ctx.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR)),
            new HumanoidModel<>(ctx.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR)),ctx.getModelManager());
    }

    @Override public HumanoidModel<CustomNpc> getModel() { return model; }
    @Override public ResourceLocation getTextureLocation(CustomNpc npc) { return getTextureResource(npc); }

    private boolean playerRig(CustomNpc npc) {
        var id=getGeoModel().getModelResource(npc);
        return NpcClient.STEVE_GEO.equals(id) || NpcClient.PLAYER_WIDE.equals(id) || NpcClient.PLAYER_SLIM.equals(id);
    }

    @Override public void renderForBone(PoseStack pose,CustomNpc npc,GeoBone bone,RenderType type,
            MultiBufferSource buffers,VertexConsumer vertices,float tick,int light,int overlay) {
        // At the root GeckoLib has already applied body yaw, scale and seated translation.
        // Render once per slot so NeoForge can supply a complete model (including children
        // of empty parts), textures, tint and animation for this exact item stack.
        if(bone.getParent()==null && bone.getName().equals("root") && playerRig(npc)) {
            for(var stack:npc.getArmorSlots()) {
                if(stack.getItem() instanceof ArmorItem) {
                    drawArmor(pose,npc,bone,buffers,tick,light);
                    break;
                }
            }
            return;
        }
        super.renderForBone(pose,npc,bone,type,buffers,vertices,tick,light,overlay);
    }

    private void drawArmor(PoseStack pose,CustomNpc npc,GeoBone root,MultiBufferSource buffers,float tick,int light) {
        model.sync(npc,root,tick);
        float yaw=Mth.rotLerp(tick,npc.yHeadRotO,npc.yHeadRot)-Mth.rotLerp(tick,npc.yBodyRotO,npc.yBodyRot);
        boolean walking=!model.riding && npc.isAlive();
        pose.pushPose();
        try {
            pose.scale(-1,-1,1);
            pose.translate(0,-1.5f,0);
            armor.render(pose,buffers,light,npc,walking?npc.walkAnimation.position(tick):0,
                walking?Math.min(1,npc.walkAnimation.speed(tick)):0,tick,npc.tickCount+tick,
                Mth.wrapDegrees(yaw),Mth.lerp(tick,npc.xRotO,npc.getXRot()));
        } finally {
            pose.popPose();
        }
    }

    static final class Rig extends HumanoidModel<CustomNpc> {
        Rig(ModelPart root) { super(root); }

        void sync(CustomNpc npc,GeoBone root,float tick) {
            young=npc.isBaby();
            riding=npc.isPassenger();
            attackTime=npc.getAttackAnim(tick);
            crouching=npc.isCrouching();
            for(var bone:root.getChildBones()) {
                var part=part(bone,this);
                if(part!=null) copyPose(bone,part,NpcHands.steveArm(npc,bone));
            }
            hat.copyFrom(head);
        }

        static void copyPose(GeoBone bone,ModelPart part,boolean holding) {
            // ModelPart uses pixels down from the shoulders. GeoBone uses pixels up from the feet.
            part.setPos(-bone.getPivotX()+bone.getPosX(),24-bone.getPivotY()-bone.getPosY(),bone.getPivotZ()+bone.getPosZ());
            float pitch=holding?NpcHands.heldPitch(bone.getRotX()):bone.getRotX();
            part.setRotation(-pitch,-bone.getRotY(),bone.getRotZ());
            part.xScale=bone.getScaleX();
            part.yScale=bone.getScaleY();
            part.zScale=bone.getScaleZ();
        }
    }

    static boolean coversOuterSkin(CustomNpc npc,GeoBone bone) {
        if(npc==null || npc.visual().skin()==null || bone.getCubes().size()!=2) return false;
        var slot=slot(bone);
        return slot!=null && slot!=EquipmentSlot.FEET && npc.getItemBySlot(slot).is(HIDES_SKIN);
    }

    // Preserve GeckoLib's per-bone attachments for other rigs and skull blocks.
    private static EquipmentSlot slot(GeoBone bone) {
        return switch(bone.getName()) {
            case "head" -> EquipmentSlot.HEAD;
            case "body","left_arm","right_arm" -> EquipmentSlot.CHEST;
            case "left_leg","right_leg" -> EquipmentSlot.LEGS;
            case "left_boot","right_boot" -> EquipmentSlot.FEET;
            default -> null;
        };
    }

    @Override protected EquipmentSlot getEquipmentSlotForBone(GeoBone bone,ItemStack stack,CustomNpc npc) {
        var slot=slot(bone);
        return slot==null?super.getEquipmentSlotForBone(bone,stack,npc):slot;
    }

    @Override protected ItemStack getArmorItemForBone(GeoBone bone,CustomNpc npc) {
        var slot=slot(bone);
        if(slot==null) return null;
        var stack=npc.getItemBySlot(slot);
        return stack.isEmpty() || stack.getItem() instanceof ArmorItem && playerRig(npc) ? null : stack;
    }

    @Override protected ModelPart getModelPartForBone(GeoBone bone,EquipmentSlot slot,ItemStack stack,CustomNpc npc,HumanoidModel<?> model) {
        return part(bone,model);
    }

    private static ModelPart part(GeoBone bone,HumanoidModel<?> model) {
        return switch(bone.getName()) {
            case "head" -> model.head;
            case "body" -> model.body;
            case "left_arm" -> model.leftArm;
            case "right_arm" -> model.rightArm;
            case "left_leg","left_boot" -> model.leftLeg;
            case "right_leg","right_boot" -> model.rightLeg;
            default -> null;
        };
    }
}
