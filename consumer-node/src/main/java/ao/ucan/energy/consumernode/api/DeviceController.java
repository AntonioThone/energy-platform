package ao.ucan.energy.consumernode.api;

import ao.ucan.energy.consumernode.device.Health;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/devices")
public class DeviceController {
    private final DeviceService service;

    public DeviceController(DeviceService service) { this.service = service; }

    @GetMapping public List<DeviceView> list() { return service.list(); }

    @GetMapping("/{id}") public DeviceView get(@PathVariable String id) { return service.get(id); }

    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    public DeviceView create(@Valid @RequestBody DeviceRequest req) { return service.create(req); }

    @PutMapping("/{id}")
    public DeviceView update(@PathVariable String id, @Valid @RequestBody DeviceRequest req) { return service.update(id, req); }

    @DeleteMapping("/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String id) { service.delete(id); }

    @PostMapping("/{id}/enable")  public DeviceView enable(@PathVariable String id)  { return service.setEnabled(id, true); }
    @PostMapping("/{id}/disable") public DeviceView disable(@PathVariable String id) { return service.setEnabled(id, false); }
    @PostMapping("/{id}/fault")   public DeviceView fault(@PathVariable String id)   { return service.setHealth(id, Health.FAULT); }
    @PostMapping("/{id}/repair")  public DeviceView repair(@PathVariable String id)  { return service.setHealth(id, Health.OK); }
}
