package radio.yl3ask.ft8yl.ui;

import android.content.Context;
import android.opengl.GLES30;
import android.opengl.GLSurfaceView;
import android.os.SystemClock;
import android.os.Trace;
import android.util.Log;

import java.nio.ByteBuffer;
import java.util.List;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

import radio.yl3ask.ft8yl.spectrum.SpectrumListener;

/** Owns the waterfall's single-channel texture on the OpenGL render thread. */
final class WaterfallSurface extends GLSurfaceView implements GLSurfaceView.Renderer {
    private static final String TAG = "WaterfallSurface";
    private static final int ROWS = SpectrumListener.HISTORY_ROWS;

    private static final String VERTEX_SHADER = String.join("\n",
            "#version 300 es",
            "out vec2 screen;",
            "void main() {",
            "    screen = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);",
            "    gl_Position = vec4(screen * 2.0 - 1.0, 0.0, 1.0);",
            "}");

    private static final String FRAGMENT_SHADER = String.join("\n",
            "#version 300 es",
            "precision highp float;",
            "precision highp int;",
            "uniform sampler2D history;",
            "uniform float newestRow;",
            "uniform float visibleRows;",
            "uniform float scrollRows;",
            "uniform float validRows;",
            "in vec2 screen;",
            "out vec4 color;",
            "",
            "void main() {",
            "    float age = (1.0 - screen.y) * visibleRows + scrollRows;",
            "    if (age >= validRows) {",
            "        color = vec4(0.0, 0.0, 0.0, 1.0);",
            "        return;",
            "    }",
            "    // Clamp before interpolation at the oldest edge, where the ring wraps.",
            "    float sampleAge = min(age, validRows - 1.0);",
            "    vec2 size = vec2(textureSize(history, 0));",
            "    float x = (screen.x * (size.x - 1.0) + 0.5) / size.x;",
            "    float y = (newestRow + sampleAge + 0.5) / size.y;",
            "    int level = int(round(texture(history, vec2(x, y)).r * 255.0));",
            "    uint rgb;",
            "    if (level < 128) {",
            "        rgb = uint(level) << 1u;",
            "    } else if (level < 192) {",
            "        rgb = 255u | uint(level - 127) << 10u;",
            "    } else {",
            "        rgb = 65535u | uint(level - 191) << 18u;",
            "    }",
            "    vec3 channels = vec3((rgb >> 16u) & 255u, (rgb >> 8u) & 255u, rgb & 255u);",
            "    color = vec4(channels / 255.0, 1.0);",
            "}");

    private final Runnable onFailure;
    private volatile WaterfallView.ScrollFrame requested = WaterfallView.ScrollFrame.EMPTY;
    private WaterfallView.ScrollFrame lastRequest = WaterfallView.ScrollFrame.EMPTY;
    private boolean wasScrolling;
    private volatile boolean failed;
    private SpectrumListener textureSource;
    private ByteBuffer rowBytes;
    private final int[] textures = new int[1];
    private int program;
    private int newestRowUniform;
    private int scrollRowsUniform;
    private int validRowsUniform;
    private long uploadedFrame;
    private int rowCount;

    WaterfallSurface(Context context, Runnable onFailure) {
        super(context);
        this.onFailure = onFailure;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setEGLContextClientVersion(3);
        setEGLConfigChooser(8, 8, 8, 0, 0, 0);
        setRenderer(this);
        setRenderMode(RENDERMODE_WHEN_DIRTY);
    }

    void present(WaterfallView.ScrollFrame frame) {
        boolean scrolling = frame.remainingRows(SystemClock.uptimeMillis()) > 0;
        if (!failed && (frame != lastRequest || scrolling || wasScrolling)) {
            lastRequest = frame;
            requested = frame;
            requestRender();
        }
        wasScrolling = scrolling;
    }

    @Override
    public void onSurfaceCreated(GL10 unused, EGLConfig config) {
        textures[0] = 0;
        textureSource = null;
        rowBytes = null;
        uploadedFrame = 0;
        rowCount = 0;
        try {
            int vertex = compile(GLES30.GL_VERTEX_SHADER, VERTEX_SHADER);
            int fragment = compile(GLES30.GL_FRAGMENT_SHADER, FRAGMENT_SHADER);
            program = GLES30.glCreateProgram();
            GLES30.glAttachShader(program, vertex);
            GLES30.glAttachShader(program, fragment);
            GLES30.glLinkProgram(program);
            int[] linked = new int[1];
            GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, linked, 0);
            GLES30.glDeleteShader(vertex);
            GLES30.glDeleteShader(fragment);
            if (linked[0] == 0) {
                throw new IllegalStateException(GLES30.glGetProgramInfoLog(program));
            }
            GLES30.glUseProgram(program);
            newestRowUniform = GLES30.glGetUniformLocation(program, "newestRow");
            scrollRowsUniform = GLES30.glGetUniformLocation(program, "scrollRows");
            validRowsUniform = GLES30.glGetUniformLocation(program, "validRows");
            GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "visibleRows"), SpectrumListener.VISIBLE_ROWS);
            GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "history"), 0);
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1);
            GLES30.glClearColor(0, 0, 0, 1);
            checkGl();
        } catch (RuntimeException error) {
            fail(error);
        }
    }

    @Override
    public void onSurfaceChanged(GL10 unused, int width, int height) {
        GLES30.glViewport(0, 0, width, height);
    }

    @Override
    public void onDrawFrame(GL10 unused) {
        if (failed) {
            return;
        }
        WaterfallView.ScrollFrame frame = requested;
        if (frame.source != textureSource) {
            textureSource = frame.source;
            uploadedFrame = 0;
            rowCount = 0;
        }
        try {
            if (textureSource != null && uploadedFrame < frame.newest) {
                Trace.beginSection("FT8YL waterfall row upload");
                try {
                    upload(textureSource.framesAfter(uploadedFrame, frame.newest));
                } finally {
                    Trace.endSection();
                }
            }
            if (rowCount == 0) {
                GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT);
                return;
            }
            GLES30.glUniform1f(newestRowUniform, textureRow(uploadedFrame));
            GLES30.glUniform1f(scrollRowsUniform, frame.remainingRows(SystemClock.uptimeMillis()));
            GLES30.glUniform1f(validRowsUniform, rowCount);
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3);
            checkGl();
        } catch (RuntimeException error) {
            fail(error);
        }
    }

    private void upload(List<SpectrumListener.Frame> frames) {
        for (SpectrumListener.Frame frame : frames) {
            if (rowBytes == null || rowBytes.capacity() != frame.bins.length) {
                allocateTexture(frame.bins.length);
            }
            if (frame.number != uploadedFrame + 1) {
                rowCount = 0;
            }
            rowBytes.clear();
            for (int bin : frame.bins) {
                rowBytes.put((byte) Math.max(0, Math.min(255, bin)));
            }
            rowBytes.flip();
            GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, textureRow(frame.number),
                    frame.bins.length, 1, GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, rowBytes);
            uploadedFrame = frame.number;
            rowCount = Math.min(rowCount + 1, ROWS);
        }
    }

    private void allocateTexture(int columns) {
        if (textures[0] != 0) {
            GLES30.glDeleteTextures(1, textures, 0);
        }
        GLES30.glGenTextures(1, textures, 0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures[0]);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_R8, columns, ROWS);
        checkGl();
        rowBytes = ByteBuffer.allocateDirect(columns);
        rowCount = 0;
    }

    private static int textureRow(long number) {
        return Math.floorMod(-number, ROWS);
    }

    private static int compile(int type, String source) {
        int shader = GLES30.glCreateShader(type);
        GLES30.glShaderSource(shader, source);
        GLES30.glCompileShader(shader);
        int[] compiled = new int[1];
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, compiled, 0);
        if (compiled[0] == 0) {
            String message = GLES30.glGetShaderInfoLog(shader);
            GLES30.glDeleteShader(shader);
            throw new IllegalStateException(message);
        }
        return shader;
    }

    private static void checkGl() {
        int error = GLES30.glGetError();
        if (error != GLES30.GL_NO_ERROR) {
            throw new IllegalStateException("OpenGL ES error 0x" + Integer.toHexString(error));
        }
    }

    private void fail(RuntimeException error) {
        failed = true;
        Log.w(TAG, "Using the Canvas waterfall after a GPU error", error);
        post(onFailure);
    }
}
