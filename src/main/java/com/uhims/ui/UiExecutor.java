package com.uhims.ui;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Shared daemon workers for blocking database and network operations. */
public final class UiExecutor {
  private static final ExecutorService EXECUTOR =
      Executors.newFixedThreadPool(
          4,
          runnable -> {
            Thread thread = new Thread(runnable, "uhims-worker");
            thread.setDaemon(true);
            return thread;
          });

  private UiExecutor() {}

  public static void execute(Runnable task) {
    EXECUTOR.execute(task);
  }
}
