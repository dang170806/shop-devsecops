package com.devon.building.controller;

import com.devon.building.IntegrationTestBase;
import com.devon.building.enums.District;
import com.devon.building.repository.BuildingRepository;
import com.devon.building.repository.entity.BuildingEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

class MainControllerIntegrationTestIT extends IntegrationTestBase {
    @Autowired
    private BuildingRepository buildingRepository;

    @BeforeEach
    void seedBuilding() {
        BuildingEntity building = new BuildingEntity();
        building.setName("Demo listing");
        building.setRentPrice(1200L);
        building.setDistrict(District.QUAN_1.name());
        buildingRepository.saveAndFlush(building);
    }

    @Test
    void productList_rendersListings() throws Exception {
        mockMvc.perform(get("/productList"))
                .andExpect(status().isOk())
                .andExpect(view().name("productList"));
    }
}
