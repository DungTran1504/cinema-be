package com.cinema.core.staff;

import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/core/admin/staff")
class StaffController {

    private final StaffService staff;

    StaffController(StaffService staff) {
        this.staff = staff;
    }

    @GetMapping
    List<StaffView> list() {
        return staff.list();
    }

    @PostMapping
    ResponseEntity<IssuedStaff> create(@RequestBody CreateStaffRequest r) {
        return issued(HttpStatus.CREATED, staff.create(r));
    }

    @PostMapping("/{id}/temp-password")
    ResponseEntity<IssuedStaff> reissuePassword(@PathVariable UUID id) {
        return issued(HttpStatus.OK, staff.reissuePassword(id));
    }

    @PatchMapping("/{id}")
    StaffView patch(@PathVariable UUID id, @RequestBody StaffService.PatchStaffRequest r) {
        return staff.patch(id, r);
    }

    private static ResponseEntity<IssuedStaff> issued(HttpStatus status, IssuedStaff staff) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(staff);
    }
}
