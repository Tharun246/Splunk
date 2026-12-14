package com.example.SplunkIntegration.Util;

import tools.jackson.databind.ObjectMapper;

public class Mapper
{
    public static String mapToJsonString(Object object) {
        try {
            return new ObjectMapper().writeValueAsString(object);
        } catch (Exception e) {
            e.printStackTrace();
        }
        return null;
    }
}
