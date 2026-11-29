package com.caderneta.logging;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.logging.LoggingInitializationContext;
import org.springframework.boot.logging.logback.LogbackLoggingSystem;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LogbackProfileConfigTest {

    @AfterEach
    void restoreDefaultLogging() throws Exception {
        initializeProfile("default");
    }

    @Test
    @DisplayName("Em producao deve logar apenas WARN/ERROR e manter INFO apenas para subida da aplicacao")
    void prodProfile_deveRestringirInfoApenasParaStartup() throws Exception {
        LoggerContext context = initializeProfile("prod");

        assertEquals(Level.WARN, context.getLogger(Logger.ROOT_LOGGER_NAME).getEffectiveLevel());
        assertEquals(Level.WARN, context.getLogger("com.caderneta.config.WebClientConfig").getEffectiveLevel());
        assertEquals(Level.WARN, context.getLogger("com.caderneta.clients.FaturaClient").getEffectiveLevel());
        assertEquals(Level.WARN, context.getLogger("com.caderneta.clients.FaturaRecuperadaClient").getEffectiveLevel());
        assertEquals(Level.WARN, context.getLogger("com.br.azevedo").getEffectiveLevel());

        assertEquals(Level.INFO, context.getLogger("com.caderneta.Application").getEffectiveLevel());
        assertEquals(Level.INFO, context.getLogger("org.springframework.boot.web.embedded.tomcat.TomcatWebServer").getEffectiveLevel());
    }

    @Test
    @DisplayName("Em local/dev deve manter nivel INFO para aplicacao e integracoes")
    void devProfile_deveManterNivelInfo() throws Exception {
        LoggerContext context = initializeProfile("dev");

        assertEquals(Level.INFO, context.getLogger(Logger.ROOT_LOGGER_NAME).getEffectiveLevel());
        assertEquals(Level.INFO, context.getLogger("com.caderneta.config.WebClientConfig").getEffectiveLevel());
        assertEquals(Level.INFO, context.getLogger("com.caderneta.clients.FaturaClient").getEffectiveLevel());
        assertEquals(Level.INFO, context.getLogger("com.caderneta.clients.FaturaRecuperadaClient").getEffectiveLevel());
    }

    private LoggerContext initializeProfile(String profile) throws Exception {
        MockEnvironment env = new MockEnvironment().withProperty("spring.application.name", "dashboard-bff");
        env.setActiveProfiles(profile);

        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        context.reset();

        LogbackLoggingSystem loggingSystem = new LogbackLoggingSystem(getClass().getClassLoader());
        loggingSystem.beforeInitialize();
        loggingSystem.initialize(
                new LoggingInitializationContext(env),
                new ClassPathResource("logback-spring.xml").getURL().toExternalForm(),
                null
        );
        return context;
    }
}
