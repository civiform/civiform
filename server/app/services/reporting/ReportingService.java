package services.reporting;

import static com.google.common.base.Preconditions.checkNotNull;

import com.google.auto.value.AutoValue;
import com.google.common.base.Preconditions;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.stream.Stream;
import javax.inject.Inject;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import play.cache.NamedCache;
import play.cache.SyncCacheApi;
import repository.ReportingRepository;
import services.DateConverter;
import views.admin.reporting.AdminReportingUtils;

/** A service responsible for logic related to collating and presenting reporting data. */
public final class ReportingService {

  private static final String MONTHLY_REPORTING_DATA_CACHE_KEY = "monthly-reporting-data";
  private static final int MONTHLY_REPORTING_DATA_CACHE_TTL_SECONDS = 60 * 60;

  private static final Comparator<ApplicationSubmissionsStat> STAT_TIMESTAMP_DESCENDING =
      Comparator.comparing((ApplicationSubmissionsStat stat) -> stat.timestamp().get()).reversed();

  private static final ImmutableList<String> SUBMISSION_DURATION_HEADERS =
      ImmutableList.of(
          "Submissions",
          "Time to complete (p25)",
          "Median time to complete",
          "Time to complete (p75)",
          "Time to complete (p99)");

  private static final ImmutableList<String> APPLICATION_COUNTS_BY_MONTH_HEADERS =
      ImmutableList.<String>builder().add("Month").addAll(SUBMISSION_DURATION_HEADERS).build();

  private static final ImmutableList<String> APPLICATION_COUNTS_BY_PROGRAM_HEADERS =
      ImmutableList.<String>builder().add("Program").addAll(SUBMISSION_DURATION_HEADERS).build();

  private final ReportingRepository reportingRepository;
  private final SyncCacheApi reportingDataCache;
  private final DateConverter dateConverter;

  @Inject
  public ReportingService(
      DateConverter dateConverter,
      ReportingRepository reportingRepository,
      @NamedCache("monthly-reporting-data") SyncCacheApi reportingDataCache) {
    this.dateConverter = checkNotNull(dateConverter);
    this.reportingRepository = Preconditions.checkNotNull(reportingRepository);
    this.reportingDataCache = Preconditions.checkNotNull(reportingDataCache);
  }

  /**
   * Application stats in two groups: one grouped by program, one grouped by submission month.
   *
   * <p>Historic monthly stats are stored in a postgres materialized view, but stats for the current
   * month are queried directly in the database. Since that is an unbounded number of rows to scan
   * we cache the result in server memory.
   */
  public MonthlyStats getMonthlyStats() {
    return reportingDataCache.getOrElseUpdate(
        MONTHLY_REPORTING_DATA_CACHE_KEY,
        this::queryAndCollateMonthlyStats,
        MONTHLY_REPORTING_DATA_CACHE_TTL_SECONDS);
  }

  /**
   * Application stats like {@link #getMonthlyStats()}, but counting only submissions to the given
   * programs, including in the all-program totals.
   *
   * @param programNames admin names of the programs to include
   */
  public MonthlyStats getMonthlyStatsForPrograms(ImmutableSet<String> programNames) {
    return collateMonthlyStats(
        getMonthlyStats().monthlySubmissionsByProgram().stream()
            .filter(stat -> programNames.contains(stat.programName()))
            .collect(ImmutableList.toImmutableList()));
  }

  /** The applications by month reporting view of {@code stats} as a CSV. */
  public String applicationCountsByMonthCsv(MonthlyStats stats) {
    return buildCsv(
        stats.monthlySubmissionsAggregated(),
        APPLICATION_COUNTS_BY_MONTH_HEADERS,
        (printer, stat) -> {
          try {
            printer.print(dateConverter.renderAsTwoDigitMonthAndYear(stat.timestamp().get()));
            printer.print(stat.applicationCount());
            printer.print(AdminReportingUtils.formatDuration(stat.submissionDurationSeconds25p()));
            printer.print(AdminReportingUtils.formatDuration(stat.submissionDurationSeconds50p()));
            printer.print(AdminReportingUtils.formatDuration(stat.submissionDurationSeconds75p()));
            printer.print(AdminReportingUtils.formatDuration(stat.submissionDurationSeconds99p()));

            printer.println();
          } catch (IOException e) {
            throw new RuntimeException(e);
          }
        });
  }

  /** The applications by program reporting view of {@code stats} as a CSV. */
  public String applicationCountsByProgramCsv(MonthlyStats stats) {
    return buildCsv(
        stats.totalSubmissionsByProgram(),
        APPLICATION_COUNTS_BY_PROGRAM_HEADERS,
        (printer, stat) -> {
          try {
            printer.print(stat.programName());
            printer.print(stat.applicationCount());
            printer.print(AdminReportingUtils.formatDuration(stat.submissionDurationSeconds25p()));
            printer.print(AdminReportingUtils.formatDuration(stat.submissionDurationSeconds50p()));
            printer.print(AdminReportingUtils.formatDuration(stat.submissionDurationSeconds75p()));
            printer.print(AdminReportingUtils.formatDuration(stat.submissionDurationSeconds99p()));

            printer.println();
          } catch (IOException e) {
            throw new RuntimeException(e);
          }
        });
  }

  /** Applications to an individual program by month as a CSV. */
  public String applicationsToProgramByMonthCsv(String programName) {
    return buildCsv(
        getMonthlyStats().monthlySubmissionsForProgram(programName),
        APPLICATION_COUNTS_BY_MONTH_HEADERS,
        (printer, stat) -> {
          try {
            printer.print(dateConverter.renderAsTwoDigitMonthAndYear(stat.timestamp().get()));
            printer.print(stat.applicationCount());
            printer.print(AdminReportingUtils.formatDuration(stat.submissionDurationSeconds25p()));
            printer.print(AdminReportingUtils.formatDuration(stat.submissionDurationSeconds50p()));
            printer.print(AdminReportingUtils.formatDuration(stat.submissionDurationSeconds75p()));
            printer.print(AdminReportingUtils.formatDuration(stat.submissionDurationSeconds99p()));

            printer.println();
          } catch (IOException e) {
            throw new RuntimeException(e);
          }
        });
  }

  private String buildCsv(
      ImmutableList<ApplicationSubmissionsStat> stats,
      ImmutableList<String> headers,
      BiConsumer<CSVPrinter, ApplicationSubmissionsStat> printFn) {
    OutputStream inMemoryBytes = new ByteArrayOutputStream();

    String[] csvHeaders = headers.toArray(String[]::new);

    try (Writer writer = new OutputStreamWriter(inMemoryBytes, StandardCharsets.UTF_8)) {
      var printer = new CSVPrinter(writer, CSVFormat.DEFAULT.builder().setHeader(csvHeaders).get());

      for (var stat : stats) {
        printFn.accept(printer, stat);
      }
    } catch (IOException e) {
      throw new RuntimeException(e);
    }

    return inMemoryBytes.toString();
  }

  private MonthlyStats queryAndCollateMonthlyStats() {
    return collateMonthlyStats(
        Stream.concat(
                reportingRepository.loadMonthlyReportingView().stream(),
                reportingRepository.loadThisMonthReportingData().stream())
            .collect(ImmutableList.toImmutableList()));
  }

  private static MonthlyStats collateMonthlyStats(
      ImmutableList<ApplicationSubmissionsStat> monthlySubmissionsByProgram) {
    return MonthlyStats.create(
        monthlySubmissionsByProgram,
        monthlySubmissionsAggregated(monthlySubmissionsByProgram),
        totalSubmissionsByProgram(monthlySubmissionsByProgram));
  }

  /** Monthly application submission stats across all programs in {@code submissions}. */
  private static ImmutableList<ApplicationSubmissionsStat> monthlySubmissionsAggregated(
      ImmutableList<ApplicationSubmissionsStat> submissions) {
    Map<Timestamp, ApplicationSubmissionsStat.Aggregator> aggregators = new HashMap<>();

    submissions.forEach(
        stat -> {
          ApplicationSubmissionsStat.Aggregator aggregator;
          if (aggregators.containsKey(stat.timestamp().get())) {
            aggregator = aggregators.get(stat.timestamp().get());
          } else {
            aggregator =
                new ApplicationSubmissionsStat.Aggregator("All", "All", stat.timestamp().get());
            aggregators.put(stat.timestamp().get(), aggregator);
          }

          aggregator.update(stat);
        });

    return aggregators.values().stream()
        .map(ApplicationSubmissionsStat.Aggregator::getAggregateStat)
        .sorted(STAT_TIMESTAMP_DESCENDING)
        .collect(ImmutableList.toImmutableList());
  }

  /** Total application submission stats for each program in {@code submissions}. */
  private static ImmutableList<ApplicationSubmissionsStat> totalSubmissionsByProgram(
      ImmutableList<ApplicationSubmissionsStat> submissions) {
    Map<String, ApplicationSubmissionsStat.Aggregator> aggregators = new HashMap<>();

    submissions.forEach(
        stat -> {
          ApplicationSubmissionsStat.Aggregator aggregator;
          if (aggregators.containsKey(stat.programName())) {
            aggregator = aggregators.get(stat.programName());
          } else {
            aggregator =
                new ApplicationSubmissionsStat.Aggregator(
                    stat.programName(), stat.enUSLocalizedProgramName());
            aggregators.put(stat.programName(), aggregator);
          }

          aggregator.update(stat);
        });

    return aggregators.values().stream()
        .map(ApplicationSubmissionsStat.Aggregator::getAggregateStat)
        .collect(ImmutableList.toImmutableList());
  }

  /** Application submission stats. */
  @AutoValue
  public abstract static class MonthlyStats {

    public static MonthlyStats create(
        ImmutableList<ApplicationSubmissionsStat> monthlySubmissionsByProgram,
        ImmutableList<ApplicationSubmissionsStat> monthlySubmissionsAggregated,
        ImmutableList<ApplicationSubmissionsStat> totalSubmissionsByProgram) {
      return new AutoValue_ReportingService_MonthlyStats(
          monthlySubmissionsByProgram, monthlySubmissionsAggregated, totalSubmissionsByProgram);
    }

    public abstract ImmutableList<ApplicationSubmissionsStat> monthlySubmissionsByProgram();

    public abstract ImmutableList<ApplicationSubmissionsStat> monthlySubmissionsAggregated();

    public abstract ImmutableList<ApplicationSubmissionsStat> totalSubmissionsByProgram();

    public ImmutableList<ApplicationSubmissionsStat> monthlySubmissionsForProgram(
        String programName) {
      return monthlySubmissionsByProgram().stream()
          .filter(stat -> stat.programName().equals(programName))
          .sorted(STAT_TIMESTAMP_DESCENDING)
          .collect(ImmutableList.toImmutableList());
    }
  }
}
