package demo;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;

public class Net implements ModInitializer {
    public record UseAbility(int targetId) implements CustomPacketPayload {
        public static final Type<UseAbility> TYPE = new Type<>(Identifier.fromNamespaceAndPath("demo", "use_ability"));
        public static final StreamCodec<RegistryFriendlyByteBuf, UseAbility> CODEC =
                StreamCodec.composite(ByteBufCodecs.VAR_INT, UseAbility::targetId, UseAbility::new);
        @Override public Type<UseAbility> type() { return TYPE; }
    }

    @Override public void onInitialize() {
        PayloadTypeRegistry.playC2S().register(UseAbility.TYPE, UseAbility.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(UseAbility.TYPE, (payload, context) -> {
            var player = context.player();
            // Never trust the client: check the target, range, cooldown and permission here.
            if (player.level().getEntity(payload.targetId()) instanceof LivingEntity target && target.closerThan(player, 5)) {
                // do the effect
            }
        });
    }
}
