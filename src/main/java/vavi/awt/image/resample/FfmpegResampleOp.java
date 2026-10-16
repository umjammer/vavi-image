/*
 * Copyright (c) 2006 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.awt.image.resample;

import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.BufferedImageOp;
import java.awt.image.ColorModel;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferByte;
import java.awt.image.DataBufferInt;
import java.awt.image.IndexColorModel;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.ByteOrder;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import vavi.awt.image.resample.jna.Avutil;
import vavi.awt.image.resample.jna.Swscale;

import static java.lang.System.getLogger;


/**
 * FfmpegResampleOp.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 060616 nsano initial version <br>
 */
public class FfmpegResampleOp implements BufferedImageOp {

    private static final Logger logger = getLogger(FfmpegResampleOp.class.getName());

    /** */
    public enum Hint {
        NONE(0),
        FAST_BILINEAR(1),
        BILINEAR(2),
        BICUBIC(4),
        X(8),
        POINT(0x10),
        AREA(0x20),
        BICUBLIN(0x40),
        GAUSS(0x80),
        SINC(0x100),
        LANCZOS(0x200),
        SPLINE(0x400);
        Hint(int value) {
            this.value = value;
        }
        final int value;
    }

    /** */
    private final Hint hint;

    /** */
    private final double sx;
    /** */
    private final double sy;

    /**
     * hint is {@link Hint#FAST_BILINEAR}
     * @param sx x scaling
     * @param sy y scaling
     */
    public FfmpegResampleOp(double sx, double sy) {
        this(sx, sy, Hint.AREA);
    }

    /**
     * @param sx x scaling
     * @param sy y scaling
     */
    public FfmpegResampleOp(double sx, double sy, Hint hint) {
        this.sx = sx;
        this.sy = sy;
        this.hint = hint;
    }

    /** native byte order dependent pixel format names (AV_PIX_FMT_RGB32_1, AV_PIX_FMT_BGR32_1) */
    private static final boolean isLE = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;

    /**
     * @param pixelFormat {@link BufferedImage#getType()}
     * @param pixelSize 24 or 32 bits
     * @param isOut TODO why bgr24 for output ???
     * @return ffmpeg pixel format
     */
    private static int toAvPixelFormat(int pixelFormat, int pixelSize, boolean isOut) {
        String name;
        if (pixelSize == 24) {
            name = isOut ? "bgr24" : "rgb24";
        } else {
            name = switch (pixelFormat) {
                case BufferedImage.TYPE_BYTE_GRAY -> "gray";
                case BufferedImage.TYPE_4BYTE_ABGR -> isLE ? "abgr" : "rgba"; // AV_PIX_FMT_RGB32_1
                default -> isLE ? "argb" : "bgra"; // AV_PIX_FMT_BGR32_1 (TYPE_INT_ARGB etc.)
            };
        }
        int format = Avutil.INSTANCE.av_get_pix_fmt(name);
        if (format == Avutil.AV_PIX_FMT_NONE) {
            throw new IllegalStateException("unknown pixel format: " + name);
        }
        return format;
    }

    /** @param buffer int[] or byte[] */
    private static void copyIn(Object buffer, Memory memory, long size) {
        if (buffer instanceof byte[] bytes) {
            memory.write(0, bytes, 0, (int) Math.min(bytes.length, size));
        } else {
            int[] ints = (int[]) buffer;
            memory.write(0, ints, 0, (int) Math.min(ints.length, size / Integer.BYTES));
        }
    }

    /** @param buffer int[] or byte[] */
    private static void copyOut(Memory memory, long size, Object buffer) {
        if (buffer instanceof byte[] bytes) {
            memory.read(0, bytes, 0, (int) Math.min(bytes.length, size));
        } else {
            int[] ints = (int[]) buffer;
            memory.read(0, ints, 0, (int) Math.min(ints.length, size / Integer.BYTES));
        }
    }

    /**
     * Resamples by libswscale.
     * @param inBuffer src pixels, int[] or byte[]
     * @param inPixelFormat src {@link BufferedImage#getType()}
     * @param inPixelSize 24 or 32 bits
     * @param inWidth src width
     * @param inHeight src height
     * @param outBuffer scaled pixels, int[] or byte[]
     * @param outPixelSize 24 or 32 bits
     * @param outWidth scaled width
     * @param outHeight scaled width
     * @param hint scaling hint, see {@link #hint}
     */
    private static void filterInternal(Object inBuffer, int inPixelFormat, int inPixelSize, int inWidth, int inHeight, Object outBuffer, int outPixelSize, int outWidth, int outHeight, int hint) {
        Avutil avutil = Avutil.INSTANCE;
        Swscale swscale = Swscale.INSTANCE;

        // 1. initialize
        int inFormat = toAvPixelFormat(inPixelFormat, inPixelSize, false);
        int outFormat = toAvPixelFormat(inPixelFormat, outPixelSize, true); // TODO original uses in pixel format also
logger.log(Level.DEBUG, "in format: " + inFormat + ", out format: " + outFormat);

        int inSize = avutil.av_image_get_buffer_size(inFormat, inWidth, inHeight, 1);
        int outSize = avutil.av_image_get_buffer_size(outFormat, outWidth, outHeight, 1);
        if (inSize < 0 || outSize < 0) {
            throw new IllegalStateException("av_image_get_buffer_size: " + inSize + ", " + outSize);
        }

        Memory inBuf = new Memory(inSize);
        inBuf.clear();
        copyIn(inBuffer, inBuf, inSize);
        Memory outBuf = new Memory(outSize);

        Memory inData = new Memory(4L * Native.POINTER_SIZE);
        int[] inLinesize = new int[4];
        avutil.av_image_fill_arrays(inData, inLinesize, inBuf, inFormat, inWidth, inHeight, 1);
        Memory outData = new Memory(4L * Native.POINTER_SIZE);
        int[] outLinesize = new int[4];
        avutil.av_image_fill_arrays(outData, outLinesize, outBuf, outFormat, outWidth, outHeight, 1);

        // 2. rescale
        Pointer swsContext = swscale.sws_getContext(inWidth, inHeight, inFormat, outWidth, outHeight, outFormat, hint | Swscale.SWS_ACCURATE_RND, null, null, null);
        if (swsContext == null) {
            throw new IllegalStateException("sws_getContext");
        }
        try {
            swscale.sws_scale(swsContext, inData, inLinesize, 0, inHeight, outData, outLinesize);
        } finally {
            swscale.sws_freeContext(swsContext);
        }

        // 3. write back
        copyOut(outBuf, outSize, outBuffer);
    }

    @Override
    public BufferedImage filter(BufferedImage src, BufferedImage dest) {

        if (src.getColorModel() instanceof IndexColorModel) {
            throw new IllegalArgumentException("Resampling cannot be performed on an indexed image");
        }

        if (dest == null) {
            dest = createCompatibleDestImage(src, src.getColorModel());
        }

        int srcPxelFormat = src.getType();
logger.log(Level.DEBUG, "src pixel format: " + src.getType());
logger.log(Level.DEBUG, "dest pixel format: " + dest.getType());

        int srcPixelSize = src.getColorModel().getPixelSize();
        int destPixelSize = dest.getColorModel().getPixelSize();
logger.log(Level.DEBUG, "src pixel size: " + src.getColorModel().getPixelSize());
logger.log(Level.DEBUG, "dest pixel size: " + dest.getColorModel().getPixelSize());

        int srcWidth = src.getWidth();
        int srcHeight = src.getHeight();

        int resizedWidth = dest.getWidth();
        int resizedHeight = dest.getHeight();

        int srcDataType = src.getRaster().getDataBuffer().getDataType();
        int destDataType = dest.getRaster().getDataBuffer().getDataType();
logger.log(Level.DEBUG, "src data type: " + src.getRaster().getDataBuffer().getDataType());
logger.log(Level.DEBUG, "dest data type: " + dest.getRaster().getDataBuffer().getDataType());

        Object srcBuffer;
        if (srcDataType == DataBuffer.TYPE_BYTE) {
            srcBuffer = ((DataBufferByte) src.getRaster().getDataBuffer()).getData();
        } else {
            srcBuffer = ((DataBufferInt) src.getRaster().getDataBuffer()).getData();
            srcPixelSize = 32;
        }
        Object destBuffer;
        if (destDataType == DataBuffer.TYPE_BYTE) {
            destBuffer = ((DataBufferByte) dest.getRaster().getDataBuffer()).getData();
        } else {
            destBuffer = ((DataBufferInt) dest.getRaster().getDataBuffer()).getData();
            destPixelSize = 32;
        }

        filterInternal(srcBuffer, srcPxelFormat, srcPixelSize, srcWidth, srcHeight, destBuffer, destPixelSize, resizedWidth, resizedHeight, hint.value);

        return dest;
    }

    /**
     * @param destCM when null, used src color model 
     */
    @Override
    public BufferedImage createCompatibleDestImage(BufferedImage src, ColorModel destCM) {
        Rectangle2D destBounds = getBounds2D(src);
        return new BufferedImage(destCM, destCM.createCompatibleWritableRaster((int) destBounds.getWidth(), (int) destBounds.getHeight()), destCM.isAlphaPremultiplied(), null);
    }

    @Override
    public Rectangle2D getBounds2D(BufferedImage src) {
        return new Rectangle(0, 0, (int) (src.getWidth() * sx), (int) (src.getHeight() * sy));
    }

    @Override
    public Point2D getPoint2D(Point2D srcPt, Point2D dstPt) {
        if (dstPt == null) {
            dstPt = new Point2D.Double();
        }
        dstPt.setLocation(srcPt.getX() * sx, srcPt.getY() * sy);
        return dstPt;
    }

    /* TODO implement */
    @Override
    public RenderingHints getRenderingHints() {
        return null;
    }
}
