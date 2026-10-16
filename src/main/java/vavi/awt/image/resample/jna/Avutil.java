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
 * libavutil (ffmpeg) JNA binding.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-10-17 nsano initial version <br>
 */
public interface Avutil extends Library {

    Avutil INSTANCE = Native.load("avutil", Avutil.class);

    /** AV_PIX_FMT_NONE */
    int AV_PIX_FMT_NONE = -1;

    /**
     * pixel format enum values differ among ffmpeg versions, so resolve them by name.
     * @return enum AVPixelFormat, {@link #AV_PIX_FMT_NONE} when not found
     */
    int av_get_pix_fmt(String name);

    int av_image_get_buffer_size(int pixFmt, int width, int height, int align);

    /**
     * @param dstData uint8_t *[4]
     * @param dstLinesize int[4]
     */
    int av_image_fill_arrays(Pointer dstData, int[] dstLinesize, Pointer src, int pixFmt, int width, int height, int align);
}
