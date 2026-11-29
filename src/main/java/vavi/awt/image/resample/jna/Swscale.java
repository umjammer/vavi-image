/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.awt.image.resample.jna;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;


/**
 * libswscale (ffmpeg) JNA binding.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-10-17 nsano initial version <br>
 */
public interface Swscale extends Library {

    Swscale INSTANCE = Native.load("swscale", Swscale.class);

    int SWS_ACCURATE_RND = 1 << 18;

    /** @return SwsContext* */
    Pointer sws_getContext(int srcW, int srcH, int srcFormat, int dstW, int dstH, int dstFormat, int flags,
                           Pointer srcFilter, Pointer dstFilter, Pointer param);

    /**
     * @param srcSlice uint8_t *const [4]
     * @param dst uint8_t *const [4]
     */
    int sws_scale(Pointer c, Pointer srcSlice, int[] srcStride, int srcSliceY, int srcSliceH,
                  Pointer dst, int[] dstStride);

    void sws_freeContext(Pointer swsContext);
}
