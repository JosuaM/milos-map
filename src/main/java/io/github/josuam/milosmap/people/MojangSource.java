package io.github.josuam.milosmap.people;

import com.mojang.authlib.GameProfile;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;

/** Mojang über die Anmeldung des Spiels (dieselbe, die Köpfe lädt), nie über den Minecraft-Server. */
final class MojangSource implements NameSource {
    @Override
    public CompletableFuture<Person> byName(String name) {
        return CompletableFuture.supplyAsync(() -> Minecraft.getInstance().services().profileResolver().fetchByName(name)
                .map(MojangSource::person).orElse(null), Util.ioPool());
    }

    @Override
    public CompletableFuture<Person> byUuid(String uuid) {
        return CompletableFuture.supplyAsync(() -> Minecraft.getInstance().services().profileResolver()
                .fetchById(UUID.fromString(NameBook.dashed(uuid))).map(MojangSource::person).orElse(null), Util.ioPool());
    }

    private static Person person(GameProfile profile) {
        return new Person(profile.id().toString().replace("-", ""), profile.name());
    }
}
