package dev.saddle.core;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.Property;

/**
 * Log4j 2 appender that copies WARN and higher events of the whole JVM into one shared {@link LogBuffer}.
 * Minecraft ships Log4j 2 on every supported version, so this module compiles against it without bundling it.
 */
public final class LogCapture extends AbstractAppender {
    private static final String APPENDER_NAME = "SaddleLogCapture";
    private static LogBuffer installed;

    private final LogBuffer buffer;

    private LogCapture(LogBuffer buffer) {
        super(APPENDER_NAME, null, null, true, Property.EMPTY_ARRAY);
        this.buffer = buffer;
    }

    /** Attaches the appender to the root logger once per JVM and returns the shared buffer. */
    public static synchronized LogBuffer install() {
        if (installed == null) {
            LogBuffer buffer = new LogBuffer();
            LogCapture appender = new LogCapture(buffer);
            appender.start();
            LoggerContext context = (LoggerContext) LogManager.getContext(false);
            Configuration config = context.getConfiguration();
            config.addAppender(appender);
            config.getRootLogger().addAppender(appender, Level.WARN, null);
            context.updateLoggers();
            installed = buffer;
        }
        return installed;
    }

    @Override
    public void append(LogEvent event) {
        // Never log or throw here: either one would loop back into this appender or break game logging.
        try {
            buffer.record(
                event.getTimeMillis(),
                event.getLevel().name(),
                event.getLoggerName(),
                event.getThreadName(),
                event.getMessage() != null ? event.getMessage().getFormattedMessage() : "",
                event.getThrown()
            );
        } catch (RuntimeException ignored) {
            // A malformed event must not reach the caller of the logger.
        }
    }
}
