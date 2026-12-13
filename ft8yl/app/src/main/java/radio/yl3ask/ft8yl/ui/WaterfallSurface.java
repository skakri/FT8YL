package radio.yl3ask.ft8yl.ui;

import android.content.Context;
import android.opengl.GLES30;
import android.opengl.GLSurfaceView;
import android.os.SystemClock;
import android.os.Trace;
import android.util.Log;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.List;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

import radio.yl3ask.ft8yl.spectrum.SpectrumListener;

/** Owns the waterfall history and per-row tuning textures on the OpenGL thread. */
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
            "uniform highp isampler2D rowTuning;",
            "uniform ivec3 viewTuning;",
            "uniform float spanHz;",
            "uniform float columnScale;",
            "uniform float newestRow;",
            "uniform float visibleRows;",
            "uniform float scrollRows;",
            "uniform float validRows;",
            "in vec2 screen;",
            "out vec4 color;",
            "",
            "ivec3 tuningAt(float row, vec2 size) {",
            "    return texelFetch(rowTuning, ivec2(0, int(mod(row, size.y))), 0).xyz;",
            "}",
            "",
            "float tunedSample(float row, vec2 size, ivec3 captured) {",
            "    float dialDelta = float(viewTuning.x - captured.x) * 1000000.0 + float(viewTuning.y - captured.y);",
            "    float bin = (dialDelta / spanHz + screen.x * float(viewTuning.z)) * float(captured.z);",
            "    if (bin < 0.0 || bin > 1.0) return 0.0;",
            "    float x = (bin - 0.5) * columnScale + 0.5;",
            "    return textureLod(history, vec2(x, (row + 0.5) / size.y), 0.0).r;",
            "}",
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
            "    float levelValue;",
            "    if (viewTuning.z == 0) {",
            "        float x = (screen.x - 0.5) * columnScale + 0.5;",
            "        float y = (newestRow + sampleAge + 0.5) / size.y;",
            "        levelValue = texture(history, vec2(x, y)).r;",
            "    } else {",
            "        float row0 = newestRow + floor(sampleAge);",
            "        float row1 = min(row0 + 1.0, newestRow + validRows - 1.0);",
            "        ivec3 first = tuningAt(row0, size);",
            "        ivec3 second = tuningAt(row1, size);",
            "        if (all(equal(first, second))) {",
            "            levelValue = tunedSample(newestRow + sampleAge, size, first);",
            "        } else {",
            "            float a = tunedSample(row0, size, first);",
            "            float b = tunedSample(row1, size, second);",
            "            levelValue = mix(a, b, fract(sampleAge));",
            "        }",
            "    }",
            "    int level = int(round(levelValue * 255.0));",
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
    private volatile Presentation requested = new Presentation(WaterfallView.ScrollFrame.EMPTY, 0, 0);

    private static final class Presentation {
        final WaterfallView.ScrollFrame scroll;
        final long dial;
        final int sideband;

        Presentation(WaterfallView.ScrollFrame scroll, long dial, int sideband) {
            this.scroll = scroll;
            this.dial = dial;
            this.sideband = sideband;
        }
    }
    private WaterfallView.ScrollFrame lastRequest = WaterfallView.ScrollFrame.EMPTY;
    private boolean wasScrolling;
    private volatile boolean failed;
    private SpectrumListener textureSource;
    private ByteBuffer rowBytes;
    private final IntBuffer rowTuning = ByteBuffer.allocateDirect(4 * Integer.BYTES)
            .order(ByteOrder.nativeOrder()).asIntBuffer();
    private final int[] textures = new int[2];
    private int tuningUniform;
    private int spanUniform;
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

    void present(WaterfallView.ScrollFrame frame, long dial, int sideband) {
        boolean scrolling = frame.remainingRows(SystemClock.uptimeMillis()) > 0;
        if (!failed && (frame != lastRequest || scrolling || wasScrolling
                || requested.dial != dial || requested.sideband != sideband)) {
            lastRequest = frame;
            requested = new Presentation(frame, dial, sideband);
            requestRender();
        }
        wasScrolling = scrolling;
    }

    @Override
    public void onSurfaceCreated(GL10 unused, EGLConfig config) {
        textures[0] = textures[1] = 0;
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
            GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "rowTuning"), 1);
            spanUniform = GLES30.glGetUniformLocation(program, "spanHz");
            tuningUniform = GLES30.glGetUniformLocation(program, "viewTuning");
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1);
            GLES30.glClearColor(0, 0, 0, 1);
            checkGl();
        } catch (RuntimeException error) {
            fail(error);
        }
    }

    private int[] reduced;

    @Override
    public void onSurfaceChanged(GL10 unused, int width, int height) {
        reduced = width > 0 && width < SpectrumListener.DISPLAY_BINS ? new int[width] : null;
        uploadedFrame = 0;
        rowCount = 0;
        GLES30.glViewport(0, 0, width, height);
        if (failed || width <= 0) return;
        // Pixel centers already match texel centers after peak pooling. On wider
        // screens align the first and last pixels with the FFT graph's endpoints.
        int bins = SpectrumListener.DISPLAY_BINS;
        float scale = width <= bins ? 1f : (bins - 1f) * width / (bins * (width - 1f));
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "columnScale"), scale);
    }

    @Override
    public void onDrawFrame(GL10 unused) {
        if (failed) {
            return;
        }
        Presentation presentation = requested;
        WaterfallView.ScrollFrame frame = presentation.scroll;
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
            GLES30.glUniform3i(tuningUniform, (int) (presentation.dial / 1_000_000),
                    (int) (presentation.dial % 1_000_000), presentation.sideband);
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3);
            checkGl();
        } catch (RuntimeException error) {
            fail(error);
        }
    }

    private void upload(List<SpectrumListener.Frame> frames) {
        if (!frames.isEmpty()) GLES30.glUniform1f(spanUniform, frames.get(0).spanHz);
        for (SpectrumListener.Frame frame : frames) {
            int[] bins = frame.bins;
            if (reduced != null) {
                SpectrumListener.resample(bins, reduced);
                bins = reduced;
            }
            if (rowBytes == null || rowBytes.capacity() != bins.length) {
                allocateTexture(bins.length);
            }
            if (frame.number != uploadedFrame + 1) {
                rowCount = 0;
            }
            rowBytes.clear();
            for (int bin : bins) {
                rowBytes.put((byte) Math.max(0, Math.min(255, bin)));
            }
            rowBytes.flip();
            int row = textureRow(frame.number);
            GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, row,
                    bins.length, 1, GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, rowBytes);
            rowTuning.clear();
            rowTuning.put((int) (frame.receiveDialHz / 1_000_000));
            rowTuning.put((int) (frame.receiveDialHz % 1_000_000));
            rowTuning.put(frame.receiveSideband);
            rowTuning.put(0);
            rowTuning.flip();
            GLES30.glActiveTexture(GLES30.GL_TEXTURE1);
            GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, row, 1, 1,
                    GLES30.GL_RGBA_INTEGER, GLES30.GL_INT, rowTuning);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            uploadedFrame = frame.number;
            rowCount = Math.min(rowCount + 1, ROWS);
        }
    }

    private void allocateTexture(int columns) {
        if (textures[0] != 0) {
            GLES30.glDeleteTextures(2, textures, 0);
        }
        GLES30.glGenTextures(2, textures, 0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures[0]);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_R8, columns, ROWS);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures[1]);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST);
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGBA32I, 1, ROWS);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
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
