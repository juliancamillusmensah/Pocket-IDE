package com.pockide.environment;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/** Shows the stack trace in DebugActivity instead of closing silently when the app crashes. */
public class SketchApplication extends Application {

	private static Context mApplicationContext;

	public static Context getContext() {
		return mApplicationContext;
	}

	@Override
	public void onCreate() {
		super.onCreate();
		mApplicationContext = getApplicationContext();

		final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
		Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
			@Override
			public void uncaughtException(Thread thread, Throwable ex) {
				if (isBackgroundCompilerWorker(thread)) {
					Log.e("PocketIDE", "Swallowed background compiler worker error on " + thread.getName(), ex);
					return;
				}
				try {
					Intent intent = new Intent(getApplicationContext(), DebugActivity.class);
					intent.putExtra("error", Log.getStackTraceString(ex));
					intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
					startActivity(intent);
				} catch (Throwable ignored) {
					if (previous != null) previous.uncaughtException(thread, ex);
					return;
				}
				android.os.Process.killProcess(android.os.Process.myPid());
				System.exit(2);
			}
		});
	}

	private static boolean isBackgroundCompilerWorker(Thread thread) {
		if (thread == null || thread == android.os.Looper.getMainLooper().getThread()) return false;
		String tName = thread.getName() != null ? thread.getName().toLowerCase(java.util.Locale.ROOT) : "";
		ThreadGroup tg = thread.getThreadGroup();
		String gName = tg != null && tg.getName() != null ? tg.getName().toLowerCase(java.util.Locale.ROOT) : "";
		return gName.contains("kotlinc") || gName.contains("d8-exec") || gName.contains("pc-local") || gName.contains("console-exec")
				|| tName.contains("kotlinc") || tName.contains("d8-worker") || tName.contains("forkjoinpool")
				|| tName.contains("kotlinx.coroutines") || tName.contains("idea") || tName.contains("daemon");
	}
}
