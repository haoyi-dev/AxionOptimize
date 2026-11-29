package org.yuan.axionOptimize.agent;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentIT {
    @Test void verifiedJvm() throws Exception {
        var artifact = Path.of("target", "AxionOptimize-Agent.jar").toAbsolutePath();
        var java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        var classpath = Path.of("target", "test-classes").toAbsolutePath() + File.pathSeparator + artifact;
        var output = Path.of("target", "agent-checks.log");
        var process = new ProcessBuilder(java, "-Xverify:all", "-javaagent:" + artifact,
            "-cp", classpath, AgentChecks.class.getName()).redirectErrorStream(true).redirectOutput(output.toFile()).start();
        try {
            assertTrue(process.waitFor(90, TimeUnit.SECONDS));
            assertEquals(0, process.exitValue(), Files.readString(output));
        } finally { process.destroyForcibly(); }
    }
}
