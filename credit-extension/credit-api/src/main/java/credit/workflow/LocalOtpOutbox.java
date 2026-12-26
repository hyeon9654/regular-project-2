package credit.workflow;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Local-demo only. Existing Python + Windows DPAPI; secret goes through stdin, never argv/logs. */
public final class LocalOtpOutbox implements SmsSender {
    private final Path root;
    public LocalOtpOutbox(Path root) {
        this.root=root.toAbsolutePath().normalize();
        if(!this.root.getFileName().toString().equals("credit-extension") || !Files.isDirectory(this.root.resolve("database")))
            throw new IllegalArgumentException("Dedicated demo root required");
    }
    public void send(UUID challenge,String code) {
        Process child=null;
        try {
            child=new ProcessBuilder(root.resolve("database/.venv/Scripts/python.exe").toString(),"-B",
                root.resolve("database/demo.py").toString(),"deliver",challenge.toString())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            try(var input=child.getOutputStream()) { input.write(code.getBytes(StandardCharsets.US_ASCII)); }
            if(!child.waitFor(10,TimeUnit.SECONDS) || child.exitValue()!=0) throw new IllegalStateException();
        } catch(Exception ignored) {
            if(child!=null && child.isAlive()) child.destroyForcibly();
            throw new WorkflowFailure("OTP_DELIVERY_FAILED",503);
        }
    }
}
