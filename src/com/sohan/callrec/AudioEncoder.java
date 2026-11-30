package com.sohan.callrec;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Encodes 48 kHz stereo PCM-16 frames to AAC-LC inside an .m4a container.
 * Uses Android's built-in MediaCodec + MediaMuxer so no native .so libraries are needed.
 */
public final class AudioEncoder {

    public static final int SAMPLE_RATE = 48000;
    public static final int CHANNELS = 2;
    public static final int BIT_RATE = 96000;

    private final File outFile;
    private final boolean dropSilent;
    private final MediaCodec codec;
    private final MediaMuxer muxer;
    private final MediaCodec.BufferInfo bufferInfo = new MediaCodec.BufferInfo();

    private int trackIndex = -1;
    private boolean muxerStarted = false;
    private long totalFramesWritten = 0;
    private int maxSampleAbs = 0;
    private boolean closed = false;

    public AudioEncoder(File outFile) throws IOException {
        this(outFile, false);
    }

    public AudioEncoder(File outFile, boolean dropSilent) throws IOException {
        this.outFile = outFile;
        this.dropSilent = dropSilent;
        File parent = outFile.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }

        MediaFormat format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, CHANNELS);
        format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        format.setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE);
        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384);

        this.codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
        this.codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        this.codec.start();

        this.muxer = new MediaMuxer(outFile.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
    }

    /**
     * Writes interleaved stereo 16-bit PCM samples.
     */
    public synchronized void writePcm(short[] samples, int sampleCount) {
        if (closed || sampleCount <= 0) {
            return;
        }
        int offset = 0;
        while (offset < sampleCount) {
            int inputIdx = codec.dequeueInputBuffer(10_000);
            if (inputIdx < 0) {
                drain(false);
                continue;
            }
            ByteBuffer inputBuf = codec.getInputBuffer(inputIdx);
            if (inputBuf == null) {
                continue;
            }
            inputBuf.clear();
            inputBuf.order(ByteOrder.LITTLE_ENDIAN);

            int maxShorts = inputBuf.remaining() / 2;
            int chunkShorts = Math.min(maxShorts, sampleCount - offset);
            for (int i = 0; i < chunkShorts; i++) {
                short s = samples[offset + i];
                int abs = (s == Short.MIN_VALUE) ? 32768 : Math.abs((int) s);
                if (abs > maxSampleAbs) {
                    maxSampleAbs = abs;
                }
                inputBuf.putShort(s);
            }

            long ptsUs = (totalFramesWritten * 1_000_000L) / SAMPLE_RATE;
            int framesInChunk = chunkShorts / CHANNELS;
            totalFramesWritten += framesInChunk;
            offset += chunkShorts;

            codec.queueInputBuffer(inputIdx, 0, chunkShorts * 2, ptsUs, 0);
            drain(false);
        }
    }

    private void drain(boolean endOfStream) {
        int eosTries = 0;
        while (true) {
            int outIdx = codec.dequeueOutputBuffer(bufferInfo, endOfStream ? 10_000 : 0);
            if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!endOfStream || ++eosTries > 50) {
                    break;
                }
            } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (!muxerStarted) {
                    trackIndex = muxer.addTrack(codec.getOutputFormat());
                    muxer.start();
                    muxerStarted = true;
                }
            } else if (outIdx >= 0) {
                ByteBuffer outBuf = codec.getOutputBuffer(outIdx);
                if (outBuf != null && (bufferInfo.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && bufferInfo.size > 0) {
                    if (!muxerStarted) {
                        trackIndex = muxer.addTrack(codec.getOutputFormat());
                        muxer.start();
                        muxerStarted = true;
                    }
                    outBuf.position(bufferInfo.offset);
                    outBuf.limit(bufferInfo.offset + bufferInfo.size);
                    muxer.writeSampleData(trackIndex, outBuf, bufferInfo);
                }
                codec.releaseOutputBuffer(outIdx, false);
                if ((bufferInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    break;
                }
            }
        }
    }

    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        try {
            int inputIdx = codec.dequeueInputBuffer(50_000);
            if (inputIdx >= 0) {
                long ptsUs = (totalFramesWritten * 1_000_000L) / SAMPLE_RATE;
                codec.queueInputBuffer(inputIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
            }
            drain(true);
        } catch (Throwable t) {
            System.err.println("[AudioEncoder] Error draining EOS: " + t.getMessage());
        }
        try {
            codec.stop();
        } catch (Throwable ignored) {
        }
        try {
            codec.release();
        } catch (Throwable ignored) {
        }
        try {
            if (muxerStarted) {
                muxer.stop();
            }
        } catch (Throwable ignored) {
        }
        try {
            muxer.release();
        } catch (Throwable ignored) {
        }
        // Delete empty or pure-silence file when dropSilent is enabled
        boolean silent = dropSilent && maxSampleAbs < 32;
        if ((!muxerStarted || silent) && outFile.exists()) {
            if (silent && muxerStarted) {
                System.out.println("[AudioEncoder] Dropping pure-silence recording (peak=" + maxSampleAbs + "): " + outFile.getName());
            }
            outFile.delete();
        }
    }

    public int getMaxSampleAbs() {
        return maxSampleAbs;
    }

    public long getDurationSeconds() {
        return totalFramesWritten / SAMPLE_RATE;
    }
}
