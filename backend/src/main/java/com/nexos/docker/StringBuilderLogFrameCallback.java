package com.nexos.docker;

import com.github.dockerjava.api.async.ResultCallback;
import com.github.dockerjava.api.model.Frame;
import com.github.dockerjava.api.model.StreamType;

import java.nio.charset.StandardCharsets;

/**
 * Accumulates docker-java log frames into a single StringBuilder.
 *
 * The default {@code LogContainerResultCallback} collects into a list of frames,
 * which is the right shape for streaming clients but overkill for the Phase 2
 * "last N lines" REST snapshot. This callback appends each frame's payload
 * (decoded as UTF-8, newlines preserved) to a buffer we return at the end.
 */
class StringBuilderLogFrameCallback extends ResultCallback.Adapter<Frame> {

    private final StringBuilder buf = new StringBuilder();

    @Override
    public void onNext(Frame frame) {
        if (frame == null) return;
        // Skip Docker's internal stream frames (stdout/stderr are the only ones
        // we want to surface to the user).
        StreamType type = frame.getStreamType();
        if (type != StreamType.STDOUT && type != StreamType.STDERR) {
            return;
        }
        byte[] payload = frame.getPayload();
        if (payload == null || payload.length == 0) return;
        String text = new String(payload, StandardCharsets.UTF_8);
        if (!text.endsWith("\n")) text = text + "\n";
        buf.append(text);
    }

    @Override
    public String toString() {
        return buf.toString();
    }
}
