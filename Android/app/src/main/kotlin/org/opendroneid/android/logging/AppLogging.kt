package org.opendroneid.android.logging

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.LoggerContext
import ch.qos.logback.classic.android.LogcatAppender
import ch.qos.logback.classic.encoder.PatternLayoutEncoder
import ch.qos.logback.core.CoreConstants
import io.github.oshai.kotlinlogging.KotlinLoggingConfiguration
import org.slf4j.ILoggerFactory
import org.slf4j.LoggerFactory

/**
 * Configures logback-android in code (there is no `logback.xml`): one logcat appender whose
 * tag comes from [FilterableTagConverter]. Code logs through kotlin-logging
 * (`private val logger = KotlinLogging.logger {}`), which reaches logback through SLF4J.
 */
object AppLogging {

    /** Call once, from `Application.onCreate`. Events below [level] are dropped. */
    fun install(level: Level, loggerFactory: ILoggerFactory = LoggerFactory.getILoggerFactory()) {
        KotlinLoggingConfiguration.logStartupMessage = false
        (loggerFactory as? LoggerContext)?.run {
            reset()
            registerFilterableTagConverter()
            getLogger(Logger.ROOT_LOGGER_NAME).apply {
                this.level = level
                addAppender(logcatAppender())
            }
        }
    }

    private fun LoggerContext.registerFilterableTagConverter() {
        @Suppress("UNCHECKED_CAST")
        val rules = getObject(CoreConstants.PATTERN_RULE_REGISTRY) as? MutableMap<String, String>
            ?: HashMap<String, String>().also { putObject(CoreConstants.PATTERN_RULE_REGISTRY, it) }
        rules[FilterableTagConverter.CONVERSION_WORD] = FilterableTagConverter::class.java.name
    }

    private fun LoggerContext.logcatAppender() = LogcatAppender().apply {
        context = this@logcatAppender
        tagEncoder = patternEncoder("%tag")
        encoder = patternEncoder("%msg")
        start()
    }

    private fun LoggerContext.patternEncoder(pattern: String) = PatternLayoutEncoder().apply {
        context = this@patternEncoder
        this.pattern = pattern
        start()
    }
}
