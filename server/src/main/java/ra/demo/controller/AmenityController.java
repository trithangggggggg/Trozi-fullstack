package ra.demo.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ra.demo.model.entity.Amenity;
import ra.demo.service.AmenityService;

import java.util.List;

@RestController
@RequestMapping("/api/amenities")
@RequiredArgsConstructor
public class AmenityController {

    private final AmenityService amenityService;

    @GetMapping
    public ResponseEntity<?> getAllAmenities() {
        List<Amenity> list = amenityService.getAllAmenities();
        return ResponseEntity.ok().header("Cache-Control", "public, max-age=300").body(list);
    }
}

