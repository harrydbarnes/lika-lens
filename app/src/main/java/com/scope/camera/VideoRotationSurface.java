package com.scope.camera;

import android.graphics.SurfaceTexture;
import android.hardware.DataSpace;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLES30;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;
import android.view.Surface;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Rotates camera pixels into the first camera's recording coordinates before encoding. */
final class VideoRotationSurface implements AutoCloseable {
    private static final String TAG = "VideoRotationSurface";
    private static final long STALE_SWITCH_SLACK_NS = 10_000_000L;
    private static final int EGL_RECORDABLE_ANDROID = 0x3142;
    private static final int EGL_GL_COLORSPACE_KHR = 0x309D;
    private static final int EGL_GL_COLORSPACE_BT2020_HLG_EXT = 0x3540;
    private static final int EGL_COLOR_COMPONENT_TYPE_EXT = 0x3339;
    private static final int EGL_COLOR_COMPONENT_TYPE_FIXED_EXT = 0x333A;
    private static final String VERTEX = "attribute vec2 p; attribute vec2 uv; uniform mat4 textureMatrix; "
            + "varying vec2 v; void main(){gl_Position=vec4(p,0.,1.);v=(textureMatrix*vec4(uv,0.,1.)).xy;}";
    private static final String FRAGMENT = "#extension GL_OES_EGL_image_external : require\n"
            + "#ifdef GL_FRAGMENT_PRECISION_HIGH\nprecision highp float;\n#else\nprecision mediump float;\n#endif\n"
            + "uniform samplerExternalOES camera; uniform sampler2D cube; uniform float useLut; uniform float lutSize; varying vec2 v;\n"
            + "vec3 sampleCube(vec3 p) {\n"
            + " float invW = 1.0 / (lutSize * lutSize);\n"
            + " float invH = 1.0 / lutSize;\n"
            + " float u = (p.r + lutSize * p.g + 0.5) * invW;\n"
            + " float w = (p.b + 0.5) * invH;\n"
            + " return texture2D(cube, vec2(u, w)).rgb;\n"
            + "}\n"
            + "void main(){\n"
            + " vec4 c = texture2D(camera, v);\n"
            + " if (useLut > 0.5) {\n"
            + "  vec3 p = clamp(c.rgb, 0.0, 1.0) * (lutSize - 1.0);\n"
            // R and B interpolate in hardware within each green slice.
            + "  float g = floor(p.g);\n"
            + "  c.rgb = mix(sampleCube(vec3(p.r,g,p.b)), sampleCube(vec3(p.r,min(g+1.,lutSize-1.),p.b)),fract(p.g));\n"
            + " }\n"
            + " gl_FragColor = c;\n"
            + "}";
    private static final String BLIT_VERTEX = "attribute vec2 p; attribute vec2 uv; varying vec2 v; "
            + "void main(){gl_Position=vec4(p,0.,1.);v=uv;}";
    private static final String BLIT_FRAGMENT = "precision mediump float; uniform sampler2D held; varying vec2 v; "
            + "void main(){gl_FragColor=texture2D(held, v);}";
    private static final String HDR_VERTEX = "#version 300 es\n"
            + "in vec2 p; in vec2 uv; uniform mat4 textureMatrix; out vec2 v;\n"
            + "void main(){gl_Position=vec4(p,0.,1.);v=(textureMatrix*vec4(uv,0.,1.)).xy;}";
    // BT.2020 YUV->RGB conversion matrices matching AndroidX CameraX ShaderProviders / Media3.
    private static final String HDR_FRAGMENT = "#version 300 es\n"
            + "#extension GL_EXT_YUV_target : require\n"
            + "precision highp float;\n"
            + "uniform __samplerExternal2DY2YEXT camera;\n"
            + "uniform int isFullRange;\n"
            + "in vec2 v;\n"
            + "out vec4 outColor;\n"
            + "const mat3 BT2020_FULL_YUV_TO_RGB = mat3(\n"
            + " 1.0000, 1.0000, 1.0000,\n"
            + " 0.0000, -0.1646, 1.8814,\n"
            + " 1.4746, -0.5714, 0.0000);\n"
            + "const mat3 BT2020_LIMITED_YUV_TO_RGB = mat3(\n"
            + " 1.1689, 1.1689, 1.1689,\n"
            + " 0.0000, -0.1881, 2.1502,\n"
            + " 1.6853, -0.6530, 0.0000);\n"
            + "void main(){\n"
            + " vec3 yuv = texture(camera, v).xyz;\n"
            + " vec3 rgb = (isFullRange == 1)\n"
            + "  ? BT2020_FULL_YUV_TO_RGB * (yuv - vec3(0.0, 0.5, 0.5))\n"
            + "  : BT2020_LIMITED_YUV_TO_RGB * (yuv - vec3(0.0625, 0.5, 0.5));\n"
            + " outColor = vec4(clamp(rgb, 0.0, 1.0), 1.0);\n"
            + "}";
    private static final String HDR_BLIT_VERTEX = "#version 300 es\n"
            + "in vec2 p; in vec2 uv; out vec2 v;\n"
            + "void main(){gl_Position=vec4(p,0.,1.);v=uv;}";
    private static final String HDR_BLIT_FRAGMENT = "#version 300 es\n"
            + "precision highp float; uniform highp sampler2D held; in vec2 v; out vec4 outColor;\n"
            + "void main(){outColor=texture(held, v);}";

    private final HandlerThread thread = new HandlerThread("VideoRotation");
    private final Handler handler;
    private final int width, height, takeOrientation;
    private final long frameIntervalNs;
    private final boolean hdr10;
    private final PreviewLookLut lookLut;
    private final FloatBuffer vertices, identityVertices, coordinates;
    private final float[] textureMatrix = new float[16];
    private final float[] samplingMatrix = new float[16];
    private final Runnable onFailure;
    private final AtomicBoolean pendingCameraFrame = new AtomicBoolean(false);
    private final VideoRecordingCoordinator.TakeClock clock = new VideoRecordingCoordinator.TakeClock();

    enum State {
        INITIALIZING,
        ACTIVE,
        DRAINING,
        CLOSED,
        FAILED
    }

    private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    private EGLContext context = EGL14.EGL_NO_CONTEXT;
    private EGLSurface window = EGL14.EGL_NO_SURFACE;
    private SurfaceTexture texture;
    private Surface input;
    private int program, textureId, lutTextureId;
    private int blitProgram, blitHeldUniform;
    private int heldFbo, heldTextureId;
    private int textureMatrixUniform, cameraUniform, isFullRangeUniform = -1;
    private int cubeUniform, useLutUniform, lutSizeUniform;
    private int inputFullRange;
    private volatile State state = State.INITIALIZING;
    private volatile boolean paused;
    private boolean acceptingFrames;
    private boolean switchingSource;
    private boolean hasRenderedFrame;
    private boolean hasHeldFrame;
    private boolean sensorTimestampRealtime;
    private boolean holdScheduled;
    private boolean fullViewportCoverage;
    private boolean dataspaceDirty = true;
    private int activeProgram;
    private long minPtsNs;
    private long sourceReadyMonoNs;
    private long lastDrainedSensorNs = Long.MIN_VALUE;
    private long nextHoldTargetNs;

    private final Runnable holdFrameRunnable = this::renderHeldFrame;

    VideoRotationSurface(Surface encoder, int width, int height, int rotation, Runnable onFailure) {
        this(encoder, width, height, rotation, null, 24, false, true, false, 0, false, onFailure);
    }

    VideoRotationSurface(Surface encoder, int width, int height, int rotation, PreviewLookLut lookLut, Runnable onFailure) {
        this(encoder, width, height, rotation, lookLut, 24, false, true, false, 0, false, onFailure);
    }

    VideoRotationSurface(Surface encoder, int width, int height, int rotation, PreviewLookLut lookLut,
                         int fps, boolean sensorTimestampRealtime, boolean startAccepting, Runnable onFailure) {
        this(encoder, width, height, rotation, lookLut, fps, sensorTimestampRealtime, startAccepting, false, 0, false, onFailure);
    }

    VideoRotationSurface(Surface encoder, int width, int height, int rotation, PreviewLookLut lookLut,
                         int fps, boolean sensorTimestampRealtime, boolean startAccepting,
                         boolean hdr10, Runnable onFailure) {
        this(encoder, width, height, rotation, lookLut, fps, sensorTimestampRealtime, startAccepting, hdr10, 0, false, onFailure);
    }

    VideoRotationSurface(Surface encoder, int width, int height, int rotation, PreviewLookLut lookLut,
                         int fps, boolean sensorTimestampRealtime, boolean startAccepting,
                         boolean hdr10, int takeOrientation, boolean mirrorHorizontal, Runnable onFailure) {
        this.width = width;
        this.height = height;
        this.takeOrientation = takeOrientation;
        this.frameIntervalNs = VideoRecordingCoordinator.frameDurationNs(fps);
        this.hdr10 = hdr10;
        // SDR film LUT grading must never run on 10-bit BT.2020 HLG frames.
        this.lookLut = hdr10 ? null : lookLut;
        this.sensorTimestampRealtime = sensorTimestampRealtime;
        this.acceptingFrames = startAccepting;
        this.fullViewportCoverage = VideoRecordingCoordinator.coversFullViewport(rotation);
        this.onFailure = onFailure;
        vertices = buffer(VideoRecordingCoordinator.recordingVertices(
                rotation, width, height, takeOrientation, mirrorHorizontal));
        identityVertices = buffer(new float[]{-1, -1, 1, -1, -1, 1, 1, 1});
        coordinates = buffer(new float[]{0, 0, 1, 0, 0, 1, 1, 1});
        thread.start();
        handler = new Handler(thread.getLooper());
        CountDownLatch ready = new CountDownLatch(1);
        RuntimeException[] failure = new RuntimeException[1];
        handler.post(() -> {
            try { initialize(encoder); }
            catch (RuntimeException e) { state = State.FAILED; failure[0] = e; }
            finally { ready.countDown(); }
        });
        try {
            if (!ready.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Video rotation initialization timed out");
            if (failure[0] != null) throw failure[0];
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            close();
            throw new IllegalStateException("Video rotation initialization interrupted", e);
        } catch (RuntimeException e) { close(); throw e; }
    }

    static ByteBuffer packLutRgbaBuffer(PreviewLookLut lut) {
        int[] px = lut.pixels;
        ByteBuffer buf = ByteBuffer.allocateDirect(px.length * 4).order(ByteOrder.nativeOrder());
        for (int c : px) {
            buf.put((byte) ((c >> 16) & 0xff));
            buf.put((byte) ((c >> 8) & 0xff));
            buf.put((byte) (c & 0xff));
            buf.put((byte) 0xff);
        }
        buf.position(0);
        return buf;
    }

    static boolean hasExtensionToken(String extensions, String token) {
        if (extensions == null || token == null || token.isEmpty()) return false;
        int start = 0;
        int len = extensions.length();
        while (start < len) {
            while (start < len && Character.isWhitespace(extensions.charAt(start))) start++;
            int end = start;
            while (end < len && !Character.isWhitespace(extensions.charAt(end))) end++;
            if (end - start == token.length() && extensions.regionMatches(start, token, 0, token.length())) {
                return true;
            }
            start = end;
        }
        return false;
    }

    static boolean isFullRangeDataSpace(int dataSpace) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return DataSpace.getRange(dataSpace) == DataSpace.RANGE_FULL;
        }
        return false;
    }

    boolean isHdr10() { return hdr10; }

    Surface inputSurface() { return input; }

    State getState() { return state; }

    private EGLConfig selectHdr10EglConfig(String eglExtensions) {
        int[][] attempts = {
                {EGL14.EGL_RED_SIZE, 10, EGL14.EGL_GREEN_SIZE, 10, EGL14.EGL_BLUE_SIZE, 10,
                        EGL14.EGL_ALPHA_SIZE, 2, EGL14.EGL_DEPTH_SIZE, 0, EGL14.EGL_STENCIL_SIZE, 0,
                        EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
                        EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                        EGL_RECORDABLE_ANDROID, 1, EGL14.EGL_NONE},
                {EGL14.EGL_RED_SIZE, 10, EGL14.EGL_GREEN_SIZE, 10, EGL14.EGL_BLUE_SIZE, 10,
                        EGL14.EGL_ALPHA_SIZE, 2, EGL14.EGL_DEPTH_SIZE, 0, EGL14.EGL_STENCIL_SIZE, 0,
                        EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
                        EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT, EGL14.EGL_NONE}
        };
        boolean hasComponentTypeExt = hasExtensionToken(eglExtensions, "EGL_EXT_pixel_format_float");
        EGLConfig[] configs = new EGLConfig[16];
        int[] count = new int[1];
        int[] value = new int[1];
        for (int[] attrs : attempts) {
            if (!EGL14.eglChooseConfig(display, attrs, 0, configs, 0, configs.length, count, 0) || count[0] <= 0) {
                continue;
            }
            if (hasComponentTypeExt) {
                for (int i = 0; i < count[0]; i++) {
                    if (configs[i] != null
                            && EGL14.eglGetConfigAttrib(display, configs[i], EGL_COLOR_COMPONENT_TYPE_EXT, value, 0)
                            && value[0] == EGL_COLOR_COMPONENT_TYPE_FIXED_EXT) {
                        return configs[i];
                    }
                }
            }
            if (configs[0] != null) return configs[0];
        }
        throw new IllegalStateException("No 10-bit EGL config available for HLG10");
    }

    private void initialize(Surface encoder) {
        if (hdr10 && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            throw new IllegalStateException("HLG10 GL rotation requires API 33+");
        }
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        check(display != EGL14.EGL_NO_DISPLAY, "get EGL display");
        int[] version = new int[2];
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) {
            display = EGL14.EGL_NO_DISPLAY;
            throw new IllegalStateException("Could not initialize EGL");
        }
        EGLConfig chosenConfig;
        int[] contextAttribs;
        int[] windowAttribs;
        if (hdr10) {
            String eglExtensions = EGL14.eglQueryString(display, EGL14.EGL_EXTENSIONS);
            check(hasExtensionToken(eglExtensions, "EGL_KHR_gl_colorspace")
                    && hasExtensionToken(eglExtensions, "EGL_EXT_gl_colorspace_bt2020_hlg"),
                    "find EGL BT.2020 HLG extensions");
            chosenConfig = selectHdr10EglConfig(eglExtensions);
            contextAttribs = new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE};
            // MediaRecorder does not expose KEY_COLOR_STANDARD/TRANSFER/RANGE, so tagging the
            // encoder window surface as BT.2020 HLG propagates accurate color aspects via gralloc.
            windowAttribs = new int[]{EGL_GL_COLORSPACE_KHR, EGL_GL_COLORSPACE_BT2020_HLG_EXT, EGL14.EGL_NONE};
        } else {
            EGLConfig[] configs = new EGLConfig[1];
            int[] count = new int[1];
            int[] attributes = {EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE,
                    EGL14.EGL_WINDOW_BIT, EGL_RECORDABLE_ANDROID, 1, EGL14.EGL_NONE};
            check(EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0) && count[0] > 0,
                    "choose recording config");
            chosenConfig = configs[0];
            contextAttribs = new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE};
            windowAttribs = new int[]{EGL14.EGL_NONE};
        }
        context = EGL14.eglCreateContext(display, chosenConfig, EGL14.EGL_NO_CONTEXT, contextAttribs, 0);
        check(context != EGL14.EGL_NO_CONTEXT, "create recording context");
        window = EGL14.eglCreateWindowSurface(display, chosenConfig, encoder, windowAttribs, 0);
        check(window != EGL14.EGL_NO_SURFACE, "create recording surface");
        check(EGL14.eglMakeCurrent(display, window, window, context), "bind recording surface");

        if (hdr10) {
            String glExtensions = GLES20.glGetString(GLES20.GL_EXTENSIONS);
            check(hasExtensionToken(glExtensions, "GL_EXT_YUV_target"),
                    "find GL_EXT_YUV_target for HLG10");
            program = linkProgram(HDR_VERTEX, HDR_FRAGMENT, "link HDR rotation shader");
            textureMatrixUniform = GLES20.glGetUniformLocation(program, "textureMatrix");
            cameraUniform = GLES20.glGetUniformLocation(program, "camera");
            isFullRangeUniform = GLES20.glGetUniformLocation(program, "isFullRange");
        } else {
            program = linkProgram(VERTEX, FRAGMENT, "link rotation shader");
            textureMatrixUniform = GLES20.glGetUniformLocation(program, "textureMatrix");
            cameraUniform = GLES20.glGetUniformLocation(program, "camera");
            cubeUniform = GLES20.glGetUniformLocation(program, "cube");
            useLutUniform = GLES20.glGetUniformLocation(program, "useLut");
            lutSizeUniform = GLES20.glGetUniformLocation(program, "lutSize");
        }

        int[] names = new int[1];
        GLES20.glGenTextures(1, names, 0);
        textureId = names[0];
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);

        GLES20.glUseProgram(program);
        GLES20.glUniform1i(cameraUniform, 0);
        if (hdr10) {
            inputFullRange = 0;
            if (isFullRangeUniform >= 0) {
                GLES20.glUniform1i(isFullRangeUniform, 0);
            }
        } else if (lookLut != null && lookLut.pixels != null
                && lookLut.pixels.length == PreviewLookLut.SIZE * PreviewLookLut.SIZE * PreviewLookLut.SIZE) {
            int[] lutNames = new int[1];
            GLES20.glGenTextures(1, lutNames, 0);
            lutTextureId = lutNames[0];
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTextureId);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1);
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA,
                    PreviewLookLut.SIZE * PreviewLookLut.SIZE, PreviewLookLut.SIZE, 0,
                    GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, packLutRgbaBuffer(lookLut));
            GLES20.glUniform1i(cubeUniform, 1);
            GLES20.glUniform1f(useLutUniform, 1.0f);
            GLES20.glUniform1f(lutSizeUniform, (float) PreviewLookLut.SIZE);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        } else {
            GLES20.glUniform1i(cubeUniform, 1);
            GLES20.glUniform1f(useLutUniform, 0.0f);
            GLES20.glUniform1f(lutSizeUniform, (float) PreviewLookLut.SIZE);
        }

        GLES20.glViewport(0, 0, width, height);
        GLES20.glClearColor(0, 0, 0, 1);
        GLES20.glEnableVertexAttribArray(0);
        GLES20.glEnableVertexAttribArray(1);
        check(GLES20.glGetError() == GLES20.GL_NO_ERROR, "configure rotation shader");

        initHeldFrameBuffer();

        texture = new SurfaceTexture(textureId);
        texture.setDefaultBufferSize(width, height);
        input = new Surface(texture);
        state = State.ACTIVE;
        texture.setOnFrameAvailableListener(t -> {
            pendingCameraFrame.set(true);
            renderFrame();
        }, handler);
    }

    private void initHeldFrameBuffer() {
        try {
            blitProgram = linkProgram(hdr10 ? HDR_BLIT_VERTEX : BLIT_VERTEX,
                    hdr10 ? HDR_BLIT_FRAGMENT : BLIT_FRAGMENT, "link hold-frame shader");
            blitHeldUniform = GLES20.glGetUniformLocation(blitProgram, "held");
            int[] tex = new int[1];
            GLES20.glGenTextures(1, tex, 0);
            heldTextureId = tex[0];
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, heldTextureId);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            if (hdr10) {
                GLES30.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES30.GL_RGB10_A2, width, height, 0,
                        GLES20.GL_RGBA, GLES30.GL_UNSIGNED_INT_2_10_10_10_REV, null);
            } else {
                GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0,
                        GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null);
            }

            int[] fbo = new int[1];
            GLES20.glGenFramebuffers(1, fbo, 0);
            heldFbo = fbo[0];
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, heldFbo);
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
                    GLES20.GL_TEXTURE_2D, heldTextureId, 0);
            int status = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER);
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
            if (status != GLES20.GL_FRAMEBUFFER_COMPLETE) {
                Log.w(TAG, "Held-frame FBO incomplete (status=" + status + "); continuing without gap fill");
                releaseHeldFrameResources();
            }
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId);
            GLES20.glGetError(); // clear any non-fatal fallback error
        } catch (RuntimeException e) {
            Log.w(TAG, "Held-frame buffer unavailable; continuing without gap fill", e);
            releaseHeldFrameResources();
        }
    }

    /** Begins forwarding frames once MediaRecorder.start() has returned. */
    void beginRecording(long startMonoNs, boolean isRealtime) {
        runOnGlSync(() -> {
            if (state != State.ACTIVE) return;
            cancelHoldSchedule();
            clock.reset();
            sensorTimestampRealtime = isRealtime;
            inputFullRange = 0;
            minPtsNs = startMonoNs;
            sourceReadyMonoNs = 0L;
            lastDrainedSensorNs = Long.MIN_VALUE;
            hasRenderedFrame = false;
            hasHeldFrame = false;
            switchingSource = false;
            acceptingFrames = true;
        });
    }

    /** Snapshots the last clean frame and blocks late frames from the closing camera. */
    void beginSourceSwitch() {
        runOnGlSync(() -> {
            if (state != State.ACTIVE) return;
            if (hasRenderedFrame && !switchingSource && heldFbo != 0) {
                snapshotHeldFrame();
            }
            switchingSource = true;
            acceptingFrames = false;
            if (!paused && hasHeldFrame) {
                scheduleFirstHoldFrame();
            }
        });
    }

    /** Drains stray buffers, applies the new lens orientation, and arms clock re-anchoring. */
    void prepareNextSource(int degrees, boolean isRealtime) {
        prepareNextSource(degrees, isRealtime, false);
    }

    /** Drains stray buffers, applies the new lens orientation and mirroring, and arms clock re-anchoring. */
    void prepareNextSource(int degrees, boolean isRealtime, boolean mirrorHorizontal) {
        float[] next = VideoRecordingCoordinator.recordingVertices(
                degrees, width, height, takeOrientation, mirrorHorizontal);
        runOnGlSync(() -> {
            if (state != State.ACTIVE) return;
            if (texture != null && pendingCameraFrame.getAndSet(false)) {
                try {
                    texture.updateTexImage();
                    lastDrainedSensorNs = texture.getTimestamp();
                } catch (RuntimeException e) {
                    Log.w(TAG, "Could not drain stale camera frame before switch", e);
                }
            }
            vertices.position(0);
            vertices.put(next);
            vertices.position(0);
            fullViewportCoverage = VideoRecordingCoordinator.coversFullViewport(degrees);
            dataspaceDirty = true;
            sensorTimestampRealtime = isRealtime;
            sourceReadyMonoNs = System.nanoTime();
            clock.changeSource();
            acceptingFrames = true;
            if (!paused && switchingSource && hasHeldFrame && !holdScheduled) {
                scheduleFirstHoldFrame();
            }
        });
    }

    void switchSource(int degrees) {
        prepareNextSource(degrees, sensorTimestampRealtime);
    }

    void setPaused(boolean isPaused) {
        this.paused = isPaused;
        handler.post(() -> {
            if (state != State.ACTIVE) return;
            if (isPaused) {
                cancelHoldSchedule();
            } else {
                clock.changeSource();
                if (switchingSource && hasHeldFrame && !holdScheduled) {
                    scheduleNextHoldFrame(System.nanoTime());
                }
            }
        });
    }

    private void runOnGlSync(Runnable action) {
        if (state == State.CLOSED || state == State.FAILED) return;
        if (Thread.currentThread() == thread) {
            action.run();
            return;
        }
        CountDownLatch done = new CountDownLatch(1);
        if (!handler.post(() -> {
            try {
                action.run();
            } finally {
                done.countDown();
            }
        })) {
            throw new IllegalStateException("Video renderer stopped");
        }
        try {
            if (!done.await(500, TimeUnit.MILLISECONDS)) {
                Log.w(TAG, "Video rotation command timed out");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void bindCameraProgram() {
        if (activeProgram != program) {
            GLES20.glUseProgram(program);
            activeProgram = program;
            if (!hdr10 && lutTextureId != 0) {
                GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTextureId);
            }
        }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId);
        if (hdr10 && isFullRangeUniform >= 0) {
            GLES20.glUniform1i(isFullRangeUniform, inputFullRange);
        }
        vertices.position(0);
        coordinates.position(0);
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, vertices);
        GLES20.glVertexAttribPointer(1, 2, GLES20.GL_FLOAT, false, 0, coordinates);
        GLES20.glUniformMatrix4fv(textureMatrixUniform, 1, false, samplingMatrix, 0);
    }

    private void snapshotHeldFrame() {
        try {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, heldFbo);
            GLES20.glViewport(0, 0, width, height);
            if (!fullViewportCoverage) {
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
            }
            bindCameraProgram();
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
            hasHeldFrame = (GLES20.glGetError() == GLES20.GL_NO_ERROR);
        } catch (RuntimeException e) {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
            hasHeldFrame = false;
            Log.w(TAG, "Could not snapshot held frame", e);
        }
    }

    private void blitHeldFrame() {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
        GLES20.glViewport(0, 0, width, height);
        if (activeProgram != blitProgram) {
            GLES20.glUseProgram(blitProgram);
            activeProgram = blitProgram;
            GLES20.glUniform1i(blitHeldUniform, 0);
        }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, heldTextureId);
        identityVertices.position(0);
        coordinates.position(0);
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, identityVertices);
        GLES20.glVertexAttribPointer(1, 2, GLES20.GL_FLOAT, false, 0, coordinates);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
    }

    private void scheduleFirstHoldFrame() {
        cancelHoldSchedule();
        long nowMonoNs = System.nanoTime();
        long lastPtsNs = clock.lastTimestampNs();
        long targetNs = lastPtsNs > 0L
                ? lastPtsNs + frameIntervalNs + clock.lastLatencyNs()
                : nowMonoNs + frameIntervalNs;
        if (targetNs < nowMonoNs) targetNs = nowMonoNs;
        if (targetNs > nowMonoNs + frameIntervalNs * 2L) targetNs = nowMonoNs + frameIntervalNs;
        nextHoldTargetNs = targetNs;
        long delayMs = Math.max(1L, (nextHoldTargetNs - nowMonoNs + 500_000L) / 1_000_000L);
        holdScheduled = true;
        handler.postDelayed(holdFrameRunnable, delayMs);
    }

    private void scheduleNextHoldFrame(long nowMonoNs) {
        nextHoldTargetNs += frameIntervalNs;
        if (nextHoldTargetNs < nowMonoNs - frameIntervalNs) {
            nextHoldTargetNs = nowMonoNs + frameIntervalNs;
        }
        long delayMs = Math.max(1L, (nextHoldTargetNs - nowMonoNs + 500_000L) / 1_000_000L);
        holdScheduled = true;
        handler.postDelayed(holdFrameRunnable, delayMs);
    }

    private void cancelHoldSchedule() {
        holdScheduled = false;
        handler.removeCallbacks(holdFrameRunnable);
    }

    private void renderHeldFrame() {
        holdScheduled = false;
        if (state != State.ACTIVE || !switchingSource || paused || !hasHeldFrame) return;
        try {
            long nowMonoNs = System.nanoTime();
            long pts = clock.nextHold(nowMonoNs, frameIntervalNs);
            blitHeldFrame();
            check(EGLExt.eglPresentationTimeANDROID(display, window, pts), "set hold frame timestamp");
            check(EGL14.eglSwapBuffers(display, window), "submit hold frame");
            scheduleNextHoldFrame(nowMonoNs);
        } catch (RuntimeException e) {
            failRenderer(e);
        }
    }

    private void updateHdrInputRange() {
        if (!hdr10 || !dataspaceDirty || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || texture == null) return;
        try {
            inputFullRange = isFullRangeDataSpace(texture.getDataSpace()) ? 1 : 0;
            dataspaceDirty = false;
        } catch (RuntimeException ignored) {
            // Keep prior range if driver rejects dataspace query on a transient buffer.
        }
    }

    private void renderFrame() {
        if (state != State.ACTIVE) return;
        try {
            pendingCameraFrame.set(false);
            texture.updateTexImage();
            if (!acceptingFrames || paused) return;

            long sensorNs = texture.getTimestamp();
            long nowMonoNs = System.nanoTime();
            long nowBootNs = SystemClock.elapsedRealtimeNanos();
            long directMonoNs = VideoRecordingCoordinator.TakeClock.resolveMonotonicNs(
                    sensorNs, nowMonoNs, nowBootNs, sensorTimestampRealtime);

            if (minPtsNs > 0L && directMonoNs != Long.MIN_VALUE && directMonoNs < minPtsNs) {
                return;
            }
            if (switchingSource) {
                if (lastDrainedSensorNs != Long.MIN_VALUE && sensorNs == lastDrainedSensorNs) {
                    return;
                }
                if (sourceReadyMonoNs > 0L && directMonoNs != Long.MIN_VALUE
                        && directMonoNs < sourceReadyMonoNs - STALE_SWITCH_SLACK_NS) {
                    return;
                }
                switchingSource = false;
                sourceReadyMonoNs = 0L;
                lastDrainedSensorNs = Long.MIN_VALUE;
                cancelHoldSchedule();
            }

            minPtsNs = 0L;
            updateHdrInputRange();
            long pts = clock.next(sensorNs, nowMonoNs, nowBootNs, sensorTimestampRealtime);
            texture.getTransformMatrix(textureMatrix);
            VideoRecordingCoordinator.recordingTextureMatrix(textureMatrix, samplingMatrix);
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
            GLES20.glViewport(0, 0, width, height);
            if (!fullViewportCoverage) {
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
            }
            bindCameraProgram();
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
            check(EGLExt.eglPresentationTimeANDROID(display, window, pts), "set frame timestamp");
            check(EGL14.eglSwapBuffers(display, window), "submit recording frame");
            hasRenderedFrame = true;
        } catch (RuntimeException e) {
            failRenderer(e);
        }
    }

    private void failRenderer(RuntimeException e) {
        state = State.FAILED;
        cancelHoldSchedule();
        Log.e(TAG, "Video rotation failed", e);
        onFailure.run();
    }

    /** Stop submitting frames before MediaRecorder.stop/reset invalidates its input. */
    void stopRendering() {
        synchronized (this) {
            if (state == State.CLOSED || state == State.FAILED) return;
            state = State.DRAINING;
        }
        CountDownLatch drained = new CountDownLatch(1);
        handler.post(() -> {
            cancelHoldSchedule();
            drained.countDown();
        });
        try { if (!drained.await(3, TimeUnit.SECONDS)) Log.w(TAG, "Rotation frame drain timed out"); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    private void releaseHeldFrameResources() {
        if (heldFbo != 0) {
            GLES20.glDeleteFramebuffers(1, new int[]{heldFbo}, 0);
            heldFbo = 0;
        }
        if (heldTextureId != 0) {
            GLES20.glDeleteTextures(1, new int[]{heldTextureId}, 0);
            heldTextureId = 0;
        }
        if (blitProgram != 0) {
            GLES20.glDeleteProgram(blitProgram);
            blitProgram = 0;
        }
        hasHeldFrame = false;
    }

    @Override public void close() {
        synchronized (this) {
            if (state == State.CLOSED) return;
            state = State.CLOSED;
        }
        CountDownLatch released = new CountDownLatch(1);
        handler.post(() -> {
            try {
                cancelHoldSchedule();
                if (texture != null) texture.setOnFrameAvailableListener(null);
                if (input != null) input.release();
                if (texture != null) texture.release();
                releaseHeldFrameResources();
                if (program != 0) GLES20.glDeleteProgram(program);
                if (textureId != 0) GLES20.glDeleteTextures(1, new int[]{textureId}, 0);
                if (lutTextureId != 0) GLES20.glDeleteTextures(1, new int[]{lutTextureId}, 0);
                if (display != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                    if (window != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, window);
                    if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context);
                    EGL14.eglReleaseThread();
                    EGL14.eglTerminate(display);
                }
            } finally { released.countDown(); thread.quitSafely(); }
        });
        try { if (!released.await(5, TimeUnit.SECONDS)) Log.w(TAG, "Rotation surface release timed out"); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    private static int linkProgram(String vertexSource, String fragmentSource, String label) {
        int vertex = shader(GLES20.GL_VERTEX_SHADER, vertexSource);
        int fragment = shader(GLES20.GL_FRAGMENT_SHADER, fragmentSource);
        int prog = GLES20.glCreateProgram();
        GLES20.glAttachShader(prog, vertex);
        GLES20.glAttachShader(prog, fragment);
        GLES20.glBindAttribLocation(prog, 0, "p");
        GLES20.glBindAttribLocation(prog, 1, "uv");
        GLES20.glLinkProgram(prog);
        GLES20.glDeleteShader(vertex);
        GLES20.glDeleteShader(fragment);
        int[] linked = new int[1];
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linked, 0);
        check(linked[0] != 0, label);
        return prog;
    }

    private static int shader(int type, String source) {
        int shader = GLES20.glCreateShader(type);
        GLES20.glShaderSource(shader, source);
        GLES20.glCompileShader(shader);
        int[] compiled = new int[1];
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0);
        if (compiled[0] == 0) {
            String error = GLES20.glGetShaderInfoLog(shader);
            GLES20.glDeleteShader(shader);
            throw new IllegalStateException("Video shader: " + error);
        }
        return shader;
    }

    private static FloatBuffer buffer(float[] values) {
        FloatBuffer buffer = ByteBuffer.allocateDirect(values.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        buffer.put(values).position(0);
        return buffer;
    }

    private static void check(boolean ok, String action) {
        if (!ok) throw new IllegalStateException("Could not " + action);
    }
}
