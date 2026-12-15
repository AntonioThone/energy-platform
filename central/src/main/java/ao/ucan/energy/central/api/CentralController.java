package ao.ucan.energy.central.api;

import ao.ucan.energy.central.engine.CentralEngine;
import ao.ucan.energy.central.messaging.Messages.CentralConfig;
import ao.ucan.energy.central.messaging.Messages.CentralState;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/central")
public class CentralController {
    private final CentralEngine engine;

    public CentralController(CentralEngine engine) { this.engine = engine; }

    @GetMapping public CentralState state() { return engine.state(); }

    @PutMapping("/config")
    public CentralState configure(@RequestBody CentralConfig c) {
        engine.configure(c);
        return engine.state();
    }
}
