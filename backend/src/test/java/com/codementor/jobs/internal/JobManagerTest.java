package com.codementor.jobs.internal;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;

import com.codementor.jobs.JobContext;
import com.codementor.jobs.JobHandler;
import com.codementor.jobs.JobType;
import com.codementor.shared.CodeMentorProperties;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.context.ApplicationEventPublisher;

/**
 * Handler registry rules (every job type now has a production handler, so these run without
 * Spring).
 */
class JobManagerTest {

  static JobHandler handler(JobType type) {
    return new JobHandler() {
      @Override
      public JobType type() {
        return type;
      }

      @Override
      public void run(JobContext ctx) {}
    };
  }

  static JobManager manager(List<JobHandler> handlers) {
    CodeMentorProperties props = mock(CodeMentorProperties.class, RETURNS_DEEP_STUBS);
    Mockito.when(props.jobs().pipelineConcurrency()).thenReturn(1);
    return new JobManager(
        mock(JobRepository.class),
        mock(JobBroadcaster.class),
        mock(ApplicationEventPublisher.class),
        handlers,
        List.of(),
        props,
        Clock.systemUTC());
  }

  @Test
  void submittingATypeWithoutHandlerFails() {
    JobManager m = manager(List.of(handler(JobType.REINDEX)));
    assertThatThrownBy(() -> m.submit(JobType.GENERATE_QUIZ, null, Map.of()))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void twoHandlersForOneTypeAreRejected() {
    assertThatThrownBy(() -> manager(List.of(handler(JobType.REINDEX), handler(JobType.REINDEX))))
        .isInstanceOf(IllegalStateException.class);
  }
}
