package com.bg7yoz.ft8cn;

import android.os.Debug;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

public final class Bench {
    public static void main(String[] args) throws Exception {
        System.load("/data/local/tmp/ft8yl-libft8tw.so");
        boolean ft4 = args.length > 1 && "ft4".equals(args[1]);
        ByteBuffer pcm = ByteBuffer.wrap(Files.readAllBytes(Paths.get(args[0]))).order(ByteOrder.LITTLE_ENDIAN);
        float[] audio = new float[pcm.remaining() / Short.BYTES];
        for (int i = 0; i < audio.length; i++) {
            audio[i] = pcm.getShort() / 32768f;
        }
        ByteBuffer input = ByteBuffer.allocateDirect(audio.length * Float.BYTES).order(ByteOrder.nativeOrder());

        for (int mode = 0; mode <= 2; mode++) {
            input.asFloatBuffer().put(audio);
            Ft8DecodedMessage.decodeFromVoice(input, 256, mode, ft4);
            double[] cpuMs = new double[7];
            double[] wallMs = new double[7];
            Set<String> messages = new LinkedHashSet<>();
            int rowCount = 0;
            for (int run = 0; run < cpuMs.length; run++) {
                input.asFloatBuffer().put(audio);
                long startedCpu = Debug.threadCpuTimeNanos();
                long startedWall = System.nanoTime();
                Ft8DecodedMessage[] rows = Ft8DecodedMessage.decodeFromVoice(input, 256, mode, ft4);
                wallMs[run] = (System.nanoTime() - startedWall) / 1e6;
                cpuMs[run] = (Debug.threadCpuTimeNanos() - startedCpu) / 1e6;
                rowCount = rows.length;
                for (Ft8DecodedMessage row : rows) {
                    messages.add(row.callsignTo + " " + row.callsignFrom + " " + row.maidenGrid);
                }
            }

            Arrays.sort(wallMs);
            Arrays.sort(cpuMs);
            System.out.printf("mode=%d cpu=%.1f ms wall=%.1f ms wall_range=%.1f–%.1f raw=%d unique=%d%n",
                    mode, cpuMs[3], wallMs[3], wallMs[0], wallMs[6], rowCount, messages.size());
            for (String message : messages) {
                System.out.println("  " + message);
            }
        }
    }
}
