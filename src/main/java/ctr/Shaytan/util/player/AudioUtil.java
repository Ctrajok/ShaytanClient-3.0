package ctr.Shaytan.util.player;

import net.minecraft.resource.Resource;
import net.minecraft.util.Identifier;
import ctr.Shaytan.manager.IMinecraft;
import ctr.Shaytan.manager.Manager;

import javax.sound.sampled.*;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.Optional;

public class AudioUtil implements IMinecraft {

    /** Общий выключатель звуков клиента (сами звуки — свои, tools/sounds/make_sounds.py). */
    public static boolean ENABLED = true;

    /** Прочитанные .wav — чтобы не лезть в ресурсы на каждый удар. */
    private static final java.util.Map<String, byte[]> cache = new java.util.concurrent.ConcurrentHashMap<>();

    private static final java.util.Map<String, Long> lastPlayed = new java.util.concurrent.ConcurrentHashMap<>();

    public static void playSound(String name) {
        playSound(name, true);
    }

    /** @param needModule false — звук своей функции (например, Durability), играет и без включённого ClientSounds */
    public static void playSound(String name, boolean needModule) {
        if (!ENABLED) return;
        if (Manager.FUNCTION_MANAGER == null || (needModule && !Manager.FUNCTION_MANAGER.clientSounds.state)) return;
        // один и тот же звук не чаще раза в 120 мс — никакого "пулемёта"
        long now = System.currentTimeMillis();
        Long prev = lastPlayed.put(name, now);
        if (prev != null && now - prev < 120L) return;
        float vol = Manager.FUNCTION_MANAGER.clientSounds.volume.get().intValue() / 100f;
        byte[] cached = cache.get(name);
        if (cached != null) {
            PLAYER.execute(() -> playSoundFromBytes(cached, vol));
            return;
        }

        Identifier id = Identifier.of("shaytanclient", "sounds/" + name);
        mc.execute(() -> {
            try {
                Optional<Resource> resourceOpt = mc.getResourceManager().getResource(id);
                if (resourceOpt.isEmpty()) {
                    System.err.println("Sound resource not found: " + id);
                    return;
                }

                Resource resource = resourceOpt.get();
                try (InputStream in = resource.getInputStream()) {
                    byte[] soundData = in.readAllBytes();
                    cache.put(name, soundData);
                    PLAYER.execute(() -> playSoundFromBytes(soundData, vol));
                }
            } catch (Exception e) {
                System.err.println("Error loading sound: " + e.getMessage());
            }
        });
    }

    /** Один фоновый поток вместо нового потока на каждый звук. */
    private static final java.util.concurrent.ExecutorService PLAYER = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Shaytan-Sounds");
        t.setDaemon(true);
        return t;
    });

    private static void playSoundFromBytes(byte[] soundData, float volume) {
        try (AudioInputStream audioInputStream = AudioSystem.getAudioInputStream(new ByteArrayInputStream(soundData))) {
            Clip clip = AudioSystem.getClip();
            clip.open(audioInputStream);

            FloatControl gainControl = (FloatControl) clip.getControl(FloatControl.Type.MASTER_GAIN);
            float dB = (float) (20 * Math.log10(volume));
            gainControl.setValue(Math.min(Math.max(dB, gainControl.getMinimum()), gainControl.getMaximum()));

            clip.start();

            clip.addLineListener(e -> {
                if (e.getType() == LineEvent.Type.STOP) {
                    clip.close();
                }
            });
        } catch (Exception e) {
            System.err.println("Error playing sound: " + e.getMessage());
        }
    }


}