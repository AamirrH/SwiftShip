package com.code.prodapp.trackingservice.services;

// Run with java -ea after compiling alongside RoadPath.java.
public class RoadPathTest {
    public static void main(String[] args) {
        // (0,0) twice, east one degree, then north three degrees.
        String road = "?????_ibE_}hQ?";
        var halfway = RoadPath.position(road, 0.5).orElseThrow();
        assert Math.abs(halfway.latitude() - 1) < 1e-8;
        assert halfway.longitude() == 1;
        assert RoadPath.position(road, 0).orElseThrow().equals(new RoadPath.Point(0, 0));
        assert RoadPath.position(road, 1).orElseThrow().equals(new RoadPath.Point(3, 1));
        for (String invalid : new String[]{null, "", "????", "!", road + "_", "??????~"}) {
            assert RoadPath.position(invalid, 0.5).isEmpty();
        }
    }
}
