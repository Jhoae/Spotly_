package kr.spotly.event.controller;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.spotly.event.dto.EventSearchFilter;
import kr.spotly.event.repository.DiscoveryRepository;
import kr.spotly.visitor.repository.VisitorActivity;
import kr.spotly.visitor.service.ViewerPresence;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/events")
public class DiscoveryController {
    private final DiscoveryRepository discovery;
    private final VisitorActivity activity;

    private final ViewerPresence presence;
    public record Viewer(UUID session, boolean opened) {}

    @PostMapping("/{id}/presence")
    public Map<String,Long> presence(@PathVariable long id,@RequestBody Viewer viewer) {
        if (viewer.session()==null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if (!activity.exists(id)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return Map.of("count", presence.touch(id, viewer.session(), viewer.opened()));
    }

    @GetMapping("/recent-views")
    public List<Map<String,Object>> recentViews() {
        var counts = presence.recentCounts();
        return discovery.recentViews(LocalDate.now(ZoneId.of("Asia/Seoul")), counts);
    }

    @GetMapping("/places")
    public List<Map<String,Object>> places() {
        return discovery.places();
    }

    @GetMapping("/discover")
    public List<Map<String,Object>> discover(@RequestParam LocalDate first,@RequestParam LocalDate last,
            @RequestParam(defaultValue="") String term,@ModelAttribute EventSearchFilter filter) {
        if (last.isBefore(first) || last.isAfter(first.plusDays(31)) || term.length()>200)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return discovery.search(first,last,filter,term);
    }

    @GetMapping("/unconfirmed-schedules")
    public List<DiscoveryRepository.ScheduleNotice> unconfirmedSchedules(@RequestParam(defaultValue="") String term) {
        if (term.length()>200) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return discovery.unconfirmedSchedules(term);
    }

    @GetMapping("/{id}/admission")
    public Map<String,Object> admission(@PathVariable long id) {
        var data = discovery.admission(id);
        data.put("sessions",activity.sessions(id));
        return data;
    }
}
