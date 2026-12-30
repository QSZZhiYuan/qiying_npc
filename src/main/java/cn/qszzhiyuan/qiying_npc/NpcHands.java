package cn.qszzhiyuan.qiying_npc;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.renderer.layer.GeoRenderLayer;
import software.bernie.geckolib.util.RenderUtil;

/** Grip transforms use model pixels, with positive X right, Y up and Z forward. */
public final class NpcHands extends GeoRenderLayer<CustomNpc> {
    private final ItemInHandRenderer items;

    NpcHands(NpcClient.Renderer renderer,ItemInHandRenderer items) {
        super(renderer);
        this.items=items;
    }

    private static boolean preset(CustomNpc npc) {
        var v=npc.visual();
        return v.appearance().equals("geo") && NpcPreset.find(v.geometry())!=null;
    }

    static boolean replacesProp(CustomNpc npc,GeoBone bone) {
        if(bone.getParent()==null) return false;
        // Only built-in rigs dedicate these children to detachable weapons and tools.
        return switch(bone.getParent().getName()) {
            case "r_rightForearm","hand_R" -> !npc.getMainHandItem().isEmpty() && preset(npc);
            case "l_leftForearm","hand_L" -> !npc.getOffhandItem().isEmpty() && preset(npc);
            default -> false;
        };
    }

    static float heldPitch(float pitch) {
        return pitch*.5f+(float)Math.PI/10;
    }

    static boolean steveArm(CustomNpc npc,GeoBone bone) {
        boolean equipped=switch(bone.getName()) {
            case "right_arm" -> !npc.getMainHandItem().isEmpty();
            case "left_arm" -> !npc.getOffhandItem().isEmpty();
            default -> false;
        };
        if(!equipped || npc.isPassenger() || !(npc.cue().isEmpty() || npc.cue().equals("@walk"))) return false;
        var v=npc.visual();
        if(v.appearance().equals("geo") && NpcClient.hasGeo(v) && !NpcClient.STEVE_GEO.equals(NpcClient.resolved(v.geometry(),"geo/",".geo.json"))) return false;
        return npc.previewAnimation.isEmpty() || npc.previewAnimation.equals("animation.steve.walk") || npc.previewAnimation.equals("animation.steve.idle");
    }

    @Override public void renderForBone(PoseStack pose,CustomNpc npc,GeoBone bone,RenderType type,
            MultiBufferSource buffers,VertexConsumer vertices,float tick,int light,int overlay) {
        boolean left;
        int down=0,forward=0;
        switch(bone.getName()) {
            case "right_hand","hand_right" -> left=false;
            case "left_hand","hand_left" -> left=true;
            case "hand_R","hand_L" -> {
                if(!preset(npc)) return;
                left=bone.getName().equals("hand_L");
                down=4;forward=2;
            }
            case "r_rightForearm","l_leftForearm" -> {
                if(!preset(npc)) return;
                left=bone.getName().equals("l_leftForearm");
                down=6;forward=2;
            }
            default -> {return;}
        }
        var stack=left?npc.getOffhandItem():npc.getMainHandItem();
        if(stack.isEmpty()) return;
        pose.pushPose();
        try {
            // GeoEntityRenderer has already rotated the bone about its pivot, including any
            // animated wrist rotation. Move to the grip without applying that rotation twice.
            RenderUtil.translateToPivotPoint(pose,bone);
            pose.translate(0,-down/16f,-forward/16f);
            apply(pose,npc.visual().handPose(left));
            // Vanilla's flipped model axes followed by X(-90), Y(180) reduce to X(-90) here.
            pose.mulPose(Axis.XP.rotationDegrees(-90));
            var context=left?ItemDisplayContext.THIRD_PERSON_LEFT_HAND:ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
            items.renderItem(npc,stack,context,left,pose,buffers,light);
        } finally {
            pose.popPose();
        }
    }

    static void apply(PoseStack pose,NpcConfig.HandPose grip) {
        pose.translate(grip.x()/16f,grip.y()/16f,-grip.z()/16f);
        if(grip.rx()!=0) pose.mulPose(Axis.XP.rotationDegrees(grip.rx()));
        if(grip.ry()!=0) pose.mulPose(Axis.YP.rotationDegrees(grip.ry()));
        if(grip.rz()!=0) pose.mulPose(Axis.ZP.rotationDegrees(grip.rz()));
    }

    // Registered mob appearances render through their own ItemInHandLayer. Scope the hook
    // to this exact client-only stand-in, including when another renderer is nested.
    private static LivingEntity actor;
    private static NpcConfig.Visual appearance;
    static void renderActor(LivingEntity entity,NpcConfig.Visual visual,float yaw,float tick,PoseStack pose,
                            MultiBufferSource buffers,int light) {
        var oldActor=actor;
        var oldVisual=appearance;
        actor=entity;
        appearance=visual;
        try {
            Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity).render(entity,yaw,tick,pose,buffers,light);
        } finally {
            actor=oldActor;
            appearance=oldVisual;
        }
    }

    public static void adjustActor(LivingEntity entity,HumanoidArm arm,PoseStack pose) {
        if(entity!=actor) return;
        var grip=appearance.handPose(arm!=entity.getMainArm());
        if(grip.equals(NpcConfig.HandPose.ZERO)) return;
        // ItemInHandLayer already translated to the grip inside its per-hand push/pop.
        pose.mulPose(Axis.XP.rotationDegrees(90));
        apply(pose,grip);
        pose.mulPose(Axis.XP.rotationDegrees(-90));
    }
}
