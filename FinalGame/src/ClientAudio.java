import java.io.BufferedInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.UnsupportedAudioFileException;

/** 게임 창 하나의 출력 장치. EDT는 재생할 효과만 표시하고 파일·장치 I/O는 전용 스레드가 맡는다. */
final class ClientAudio implements AutoCloseable {
    static final int RATE = 24_000;
    private static final AudioFormat FORMAT = new AudioFormat(RATE, 16, 2, true, false);
    static final int FRAMES = 240;
    enum Track {
        LOBBY("lobby"), DUNGEON("dungeon");
        final String file;
        Track(String file) { this.file = file; }
    }
    private final AtomicInteger pending = new AtomicInteger();
    final ClientVolume volume = new ClientVolume();
    private volatile Track track = Track.LOBBY;
    private volatile boolean closed;

    void start() {
        var worker = new Thread(this::output, "boogi-audio");
        worker.setDaemon(true);
        worker.start();
    }

    void play(MvpSound effect) {
        int bit = 1 << effect.ordinal();
        pending.getAndUpdate(value -> value | bit);
    }

    void music(Track scene) { track = scene; }

    @Override public void close() { closed = true; volume.close(); }

    private void output() {
        try {
            var mixer = new Mixer();
            byte[] block = new byte[FRAMES * FORMAT.getFrameSize()];
            try (SourceDataLine line = AudioSystem.getSourceDataLine(FORMAT)) {
                line.open(FORMAT, block.length * 4);
                line.start();
                while (!closed) {
                    mixer.render(pending.getAndSet(0), track, volume.get(ClientVolume.Channel.EFFECTS),
                            volume.get(ClientVolume.Channel.MUSIC), block);
                    line.write(block, 0, block.length);
                }
            }
        } catch (IOException | UnsupportedAudioFileException | LineUnavailableException
                | IllegalArgumentException | SecurityException e) {
            System.err.println("게임 오디오를 시작할 수 없습니다. " + e);
        }
    }

    static short[] load(String file) throws IOException, UnsupportedAudioFileException {
        var resource = ClientAudio.class.getResourceAsStream("/assets/audio/" + file + ".wav");
        if (resource == null) { throw new IOException("누락된 오디오 파일 " + file); }
        try (var bytes = new BufferedInputStream(resource); var wav = AudioSystem.getAudioInputStream(bytes)) {
            if (!FORMAT.matches(wav.getFormat())) { throw new IOException("지원하지 않는 오디오 형식 " + file); }
            var data = ByteBuffer.wrap(wav.readAllBytes()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
            short[] samples = new short[data.remaining()];
            if (samples.length < 2 || samples.length % 2 != 0) { throw new IOException("빈 오디오 파일 " + file); }
            data.get(samples);
            return samples;
        }
    }

    static final class Mixer {
        private static final float FADE_STEP = 1f / (RATE * 0.48f);
        private final MvpSound[] effects = MvpSound.values();
        private final Track[] tracks = Track.values();
        private final short[][] songs = new short[tracks.length][];
        private final int[] positions = new int[tracks.length];
        private final float[] gains = new float[tracks.length];
        private final short[][] clips = new short[effects.length][];
        private final int[] cursors = new int[effects.length * 2];
        private final int[] nextVoice = new int[effects.length];
        private final int[] sum = new int[FRAMES * 2];

        Mixer() throws IOException, UnsupportedAudioFileException {
            Arrays.fill(cursors, -1);
            for (var effect : effects) { clips[effect.ordinal()] = load(effect.file); }
            for (var scene : tracks) { songs[scene.ordinal()] = load(scene.file); }
        }

        void render(int requested, Track scene, int effectPercent, int musicPercent, byte[] output) {
            Arrays.fill(sum, 0);
            for (int effect = 0; effect < effects.length; effect++) {
                if ((requested & (1 << effect)) != 0) {
                    cursors[2 * effect + nextVoice[effect]] = 0;
                    nextVoice[effect] ^= 1;
                }
                mixVoice(clips[effect], 2 * effect);
                mixVoice(clips[effect], 2 * effect + 1);
            }
            float effectLevel = effectPercent / 100f;
            for (int i = 0; i < sum.length; i++) { sum[i] = Math.round(sum[i] * effectLevel); }
            for (var candidate : tracks) { mixMusic(candidate.ordinal(), candidate == scene, musicPercent / 100f); }
            for (int i = 0; i < sum.length; i++) {
                int value = Math.clamp(sum[i], Short.MIN_VALUE, Short.MAX_VALUE);
                output[i * 2] = (byte) value;
                output[i * 2 + 1] = (byte) (value >> 8);
            }
        }

        private void mixMusic(int index, boolean selected, float volume) {
            if (!selected && gains[index] == 0) { return; }
            short[] song = songs[index];
            int pos = positions[index];
            float gain = gains[index];
            for (int i = 0; i < sum.length; i += 2) {
                gain = selected ? Math.min(1f, gain + FADE_STEP) : Math.max(0f, gain - FADE_STEP);
                if (gain == 0) { pos = 0; break; }
                float level = volume * gain;
                sum[i] += Math.round(song[pos++] * level);
                sum[i + 1] += Math.round(song[pos++] * level);
                if (pos == song.length) { pos = 0; }
            }
            positions[index] = pos;
            gains[index] = gain;
        }

        private void mixVoice(short[] clip, int voice) {
            int pos = cursors[voice];
            if (pos < 0) { return; }
            int count = Math.min(sum.length, clip.length - pos);
            for (int i = 0; i < count; i++) { sum[i] += clip[pos + i]; }
            cursors[voice] = pos + count < clip.length ? pos + count : -1;
        }
    }
}
