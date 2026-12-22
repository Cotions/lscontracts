package dev.lscontracts;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/**
 * AFK video: while you stand still (PvP off), keeps recording your own game screen into a rolling
 * buffer in RAM (about the last minute, older parts are overwritten). When something hits you, it
 * keeps going 15 more seconds and saves a clip with ~30 s before the hit and 15 s after it.
 *
 * Frames come from the game itself (like F2 screenshots), so other windows on top don't matter.
 * The encoding is done by ffmpeg (must be installed). While recording, a small box in the corner
 * shows the time and the players near you, what they hold, and who is facing you: it's in the video.
 */
public final class AfkRecorder {
	private AfkRecorder() {}

	private static final long FRAME_MS = 100; // 10 fps
	private static final int SEGMENT_S = 5, SEGMENTS = 14, MAX_W = 1280;
	private static final long BEFORE_MS = 30_000, AFTER_MS = 15_000, MAX_AFTER_MS = 60_000;
	private static final DateTimeFormatter FILE = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss", Locale.ROOT);
	private static final DateTimeFormatter HMS = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT);

	private static Boolean ffmpegOk;
	private static boolean warned;

	private static Process ffmpeg;
	private static Thread writer;
	private static BlockingQueue<byte[]> frames;
	private static int w, h;
	private static long lastFrameMs;
	private static boolean grabbing, warnedGrab;

	/**
	 * Shrink factor so the frame is about 1280 wide. Minecraft only accepts a factor that divides
	 * both sides exactly (an odd-sized window would throw on every frame), so step down until it does.
	 */
	private static int scaleFor(com.mojang.blaze3d.pipeline.RenderTarget t) {
		int s = Math.max(1, (int) Math.ceil(t.width / (double) MAX_W));
		while (s > 1 && (t.width % s != 0 || t.height % s != 0)) s--;
		return s;
	}

	private static long hitAt, saveAt;
	private static State.AfkEntry hitEntry;
	private static String clipName;

	private static List<String> overlay = List.of();
	private static long overlayAt;

	private static File segDir;

	/**
	 * Where the rolling buffer lives: in RAM (/dev/shm on Linux, a few MB), so nothing is written to
	 * the disk until a hit saves a clip. Without /dev/shm (Windows) it falls back to the game folder.
	 */
	private static File segDir() {
		if (segDir != null) return segDir;
		File game = Minecraft.getInstance().gameDirectory;
		File shm = new File("/dev/shm");
		String id = Integer.toHexString(game.getAbsolutePath().hashCode());
		segDir = shm.isDirectory() && shm.canWrite() ? new File(shm, "lscontracts-rec-" + id) : new File(game, "lscontracts-rec");
		return segDir;
	}

	public static boolean recording() {
		return ffmpeg != null;
	}

	public static void tick(Minecraft mc, boolean wanted) {
		long now = System.currentTimeMillis();
		boolean saving = saveAt > 0;
		boolean want = State.saved.afkRecording && mc.player != null && (wanted || saving);
		if (want && ffmpegOk == null) checkFfmpeg();
		if (want && Boolean.FALSE.equals(ffmpegOk)) {
			if (!warned && mc.player != null) {
				warned = true;
				mc.player.sendSystemMessage(Component.literal("[LS] AFK video needs ffmpeg installed (screenshots still work).").withStyle(ChatFormatting.YELLOW));
			}
			want = false;
		}
		if (!want) {
			if (ffmpeg != null) stop();
			return;
		}

		if (now - overlayAt >= 500) {
			overlayAt = now;
			List<String> l = new ArrayList<>();
			l.add("● REC  " + LocalDateTime.now().format(HMS) + "  " + mc.player.getName().getString() + "  PvP " + (State.saved.pvp.isEmpty() ? "?" : State.saved.pvp));
			l.addAll(AfkWatch.nearby(mc, 6));
			overlay = l;
		}

		if (grabbing && now - lastFrameMs > 2000) grabbing = false; // the GPU copy never came back (window resized): try again
		if (!grabbing && now - lastFrameMs >= FRAME_MS) {
			lastFrameMs = now;
			grabbing = true;
			try {
				Screenshot.takeScreenshot(Ui.mainTarget(mc), scaleFor(Ui.mainTarget(mc)), AfkRecorder::onFrame);
			} catch (RuntimeException e) {
				grabbing = false;
				if (!warnedGrab) {
					warnedGrab = true;
					LsContracts.LOG.warn("[lscontracts] AFK video frame grab failed", e);
				}
			}
		}

		if (saving && now >= saveAt) {
			saveAt = 0;
			saveClip();
		}
	}

	private static void onFrame(NativeImage img) {
		grabbing = false;
		try (img) {
			int iw = img.getWidth() & ~1, ih = img.getHeight() & ~1;
			if (iw < 16 || ih < 16) return;
			if (ffmpeg == null || iw != w || ih != h) {
				stop();
				start(iw, ih);
				if (ffmpeg == null) return;
			}
			int[] px = img.getPixelsABGR();
			int fullW = img.getWidth();
			ByteBuffer bb = ByteBuffer.allocate(iw * ih * 4).order(ByteOrder.LITTLE_ENDIAN);
			java.nio.IntBuffer ib = bb.asIntBuffer();
			for (int y = 0; y < ih; y++) ib.put(y * iw, px, y * fullW, iw);
			frames.offer(bb.array()); // full queue = encoder is behind: drop this frame
		} catch (RuntimeException e) {
			LsContracts.LOG.warn("[lscontracts] AFK video frame failed", e);
		}
	}

	private static void start(int iw, int ih) {
		File dir = segDir();
		dir.mkdirs();
		File[] old = dir.listFiles((d, n) -> n.endsWith(".ts"));
		if (old != null) for (File f : old) f.delete();
		List<String> cmd = List.of("ffmpeg", "-hide_banner", "-loglevel", "error", "-y",
				"-f", "rawvideo", "-pix_fmt", "rgba", "-s", iw + "x" + ih, "-use_wallclock_as_timestamps", "1", "-i", "-",
				"-fps_mode", "cfr", "-r", "10",
				// Odd-sized windows can't be shrunk by Minecraft, so ffmpeg does it (no-op when already small).
				"-vf", "scale='min(" + MAX_W + ",iw)':-2:flags=bilinear", "-c:v", "libx264", "-preset", "ultrafast", "-crf", "27", "-pix_fmt", "yuv420p", "-g", "20",
				"-f", "segment", "-segment_time", String.valueOf(SEGMENT_S), "-segment_wrap", String.valueOf(SEGMENTS),
				"-segment_format", "mpegts", "-reset_timestamps", "1", new File(dir, "seg%02d.ts").getAbsolutePath());
		try {
			Process p = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(new File(dir, "ffmpeg.log")).start();
			ffmpeg = p;
			w = iw;
			h = ih;
			BlockingQueue<byte[]> q = new ArrayBlockingQueue<>(6);
			frames = q;
			OutputStream out = p.getOutputStream();
			writer = new Thread(() -> {
				try (out) {
					while (p.isAlive()) {
						byte[] f = q.poll(1, java.util.concurrent.TimeUnit.SECONDS);
						if (f == null) {
							if (frames != q) break;
							continue;
						}
						if (f.length == 0) break;
						out.write(f);
					}
				} catch (IOException | InterruptedException ignored) {
				}
			}, "lscontracts-afk-video");
			writer.setDaemon(true);
			writer.start();
		} catch (IOException e) {
			ffmpegOk = false;
			ffmpeg = null;
		}
	}

	private static void stop() {
		if (frames != null) frames.offer(new byte[0]);
		frames = null;
		ffmpeg = null;
		writer = null;
		w = h = 0;
	}

	/** A hit while AFK: save a clip once 15 more seconds are recorded. */
	public static void onHit(State.AfkEntry entry, boolean newIncident) {
		if (!State.saved.afkRecording || ffmpeg == null) return;
		long now = System.currentTimeMillis();
		if (newIncident || saveAt == 0) {
			hitAt = now;
			hitEntry = entry;
			clipName = "lsafk-" + LocalDateTime.now().format(FILE) + ".mp4";
		}
		saveAt = Math.min(now + AFTER_MS, hitAt + MAX_AFTER_MS);
	}

	private static void saveClip() {
		File[] segs = segDir().listFiles((d, n) -> n.endsWith(".ts"));
		if (segs == null || segs.length == 0) return;
		long from = hitAt - BEFORE_MS - SEGMENT_S * 1000L;
		List<File> use = new ArrayList<>(Arrays.stream(segs).filter(f -> f.lastModified() >= from).toList());
		use.sort(Comparator.comparingLong(File::lastModified));
		if (use.isEmpty()) return;
		File out = new File(AfkWatch.shotsDir(), clipName);
		State.AfkEntry entry = hitEntry;
		String name = clipName;
		// Copy the parts now (they get overwritten later), join them in the background.
		File tmp = new File(segDir(), "clip-" + System.currentTimeMillis());
		tmp.mkdirs();
		List<String> parts = new ArrayList<>();
		for (int i = 0; i < use.size(); i++) {
			File c = new File(tmp, i + ".ts");
			try {
				java.nio.file.Files.copy(use.get(i).toPath(), c.toPath());
				parts.add(c.getAbsolutePath());
			} catch (IOException ignored) {
			}
		}
		Thread t = new Thread(() -> {
			try {
				AfkWatch.shotsDir().mkdirs();
				Process p = new ProcessBuilder("ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-i", "concat:" + String.join("|", parts),
						"-c", "copy", "-movflags", "+faststart", out.getAbsolutePath()).redirectErrorStream(true)
						.redirectOutput(new File(tmp, "join.log")).start();
				boolean ok = p.waitFor() == 0 && out.length() > 0;
				Minecraft.getInstance().execute(() -> {
					if (ok && entry != null) {
						entry.shots.add(0, name);
						State.save();
					}
					var player = Minecraft.getInstance().player;
					if (player != null) player.sendSystemMessage(Component.literal(ok ? "[LS] AFK video saved: " + name : "[LS] AFK video failed (see lscontracts-rec)")
							.withStyle(ok ? ChatFormatting.GREEN : ChatFormatting.RED));
				});
				if (ok) {
					File[] fs = tmp.listFiles();
					if (fs != null) for (File f : fs) f.delete();
					tmp.delete();
				}
			} catch (IOException | InterruptedException e) {
				LsContracts.LOG.warn("[lscontracts] AFK video join failed", e);
			}
		}, "lscontracts-afk-clip");
		t.setDaemon(true);
		t.start();
	}

	private static void checkFfmpeg() {
		try {
			Process p = new ProcessBuilder("ffmpeg", "-version").redirectErrorStream(true).start();
			p.getInputStream().transferTo(OutputStream.nullOutputStream());
			ffmpegOk = p.waitFor() == 0;
		} catch (IOException | InterruptedException e) {
			ffmpegOk = false;
		}
	}

	/** The box in the corner while recording (part of the video). */
	public static void render(GuiGraphicsExtractor g) {
		if (ffmpeg == null || overlay.isEmpty()) return;
		Minecraft mc = Minecraft.getInstance();
		int lw = 0;
		for (String s : overlay) lw = Math.max(lw, mc.font.width(s));
		int sw = mc.getWindow().getGuiScaledWidth(), sh = mc.getWindow().getGuiScaledHeight();
		int x = sw - lw - 6, y = sh - overlay.size() * 10 - 30;
		g.fill(x - 3, y - 3, sw - 2, y + overlay.size() * 10 - 1, 0x99000000);
		for (int i = 0; i < overlay.size(); i++) {
			String s = overlay.get(i);
			int color = i == 0 ? 0xFFFF5555 : s.contains("AIMING") || s.contains("FACING YOU") || s.contains("USING") ? 0xFFFCA5A5 : 0xFFE5E7EB;
			g.text(mc.font, s, x, y + i * 10, color, true);
		}
	}
}
