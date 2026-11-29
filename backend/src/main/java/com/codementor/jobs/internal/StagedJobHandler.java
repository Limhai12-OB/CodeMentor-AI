package com.codementor.jobs.internal;

import com.codementor.jobs.JobCancelledException;
import com.codementor.jobs.JobContext;
import com.codementor.jobs.JobHandler;
import com.codementor.jobs.JobStage;
import com.codementor.jobs.JobType;
import java.util.Comparator;
import java.util.List;

/** Runs the {@link JobStage}s of one job type in order as a single job. */
final class StagedJobHandler implements JobHandler {

  private final JobType type;
  private final List<JobStage> stages;

  StagedJobHandler(JobType type, List<JobStage> stages) {
    this.type = type;
    this.stages = stages.stream().sorted(Comparator.comparingInt(JobStage::order)).toList();
  }

  @Override
  public JobType type() {
    return type;
  }

  List<JobStage> stages() {
    return stages;
  }

  @Override
  public void run(JobContext context) throws Exception {
    for (JobStage stage : stages) {
      context.throwIfCancelled();
      context.stage(stage.name());
      try {
        stage.run(context);
      } catch (Exception | Error e) {
        boolean cancelled = e instanceof JobCancelledException;
        try {
          stage.aborted(context, e, cancelled);
        } catch (RuntimeException cleanupFailure) {
          e.addSuppressed(cleanupFailure);
        }
        throw e;
      }
    }
    for (JobStage stage : stages) {
      stage.afterAll(context);
    }
  }
}
