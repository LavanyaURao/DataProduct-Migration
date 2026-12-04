package com.lavanya.migration.translator;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DataTypeMapperTest {

    @Test
    void mapsIdentityColumnsToNumericTypes() {
        assertEquals("INTEGER", DataTypeMapper.mapToSnowflakeType("int identity", 10, 0));
        assertEquals("BIGINT", DataTypeMapper.mapToSnowflakeType("bigint identity", 19, 0));
        assertEquals("SMALLINT", DataTypeMapper.mapToSnowflakeType("smallint identity", 5, 0));
        assertEquals("NUMBER(3)", DataTypeMapper.mapToSnowflakeType("tinyint identity", 3, 0));
        assertEquals("NUMBER(18,0)", DataTypeMapper.mapToSnowflakeType("numeric() identity", 18, 0));
    }

    @Test
    void mapsMaxStringTypesWithoutInvalidLengths() {
        assertEquals("VARCHAR", DataTypeMapper.mapToSnowflakeType("varchar", 2_147_483_647, 0));
        assertEquals("VARCHAR", DataTypeMapper.mapToSnowflakeType("nvarchar", 1_073_741_823, 0));
        assertEquals("VARCHAR", DataTypeMapper.mapToSnowflakeType("nvarchar", -1, 0));
        assertEquals("VARCHAR(255)", DataTypeMapper.mapToSnowflakeType("nvarchar", 255, 0));
        assertEquals("CHAR(10)", DataTypeMapper.mapToSnowflakeType("nchar", 10, 0));
    }

    @Test
    void mapsPrecisionNumericAndMoneyTypes() {
        assertEquals("NUMBER(12,2)", DataTypeMapper.mapToSnowflakeType("decimal", 12, 2));
        assertEquals("NUMBER(38,4)", DataTypeMapper.mapToSnowflakeType("numeric", 50, 4));
        assertEquals("NUMBER(19,4)", DataTypeMapper.mapToSnowflakeType("money", 19, 4));
        assertEquals("NUMBER(10,4)", DataTypeMapper.mapToSnowflakeType("smallmoney", 10, 4));
    }

    @Test
    void mapsTemporalBooleanSemiStructuredAndBinaryTypes() {
        assertEquals("BOOLEAN", DataTypeMapper.mapToSnowflakeType("bit", 1, 0));
        assertEquals("DATE", DataTypeMapper.mapToSnowflakeType("date", 10, 0));
        assertEquals("TIME", DataTypeMapper.mapToSnowflakeType("time", 16, 7));
        assertEquals("TIMESTAMP_NTZ", DataTypeMapper.mapToSnowflakeType("datetime2", 27, 7));
        assertEquals("TIMESTAMP_TZ", DataTypeMapper.mapToSnowflakeType("datetimeoffset", 34, 7));
        assertEquals("VARCHAR(36)", DataTypeMapper.mapToSnowflakeType("uniqueidentifier", 36, 0));
        assertEquals("VARIANT", DataTypeMapper.mapToSnowflakeType("xml", 0, 0));
        assertEquals("VARIANT", DataTypeMapper.mapToSnowflakeType("json", 0, 0));
        assertEquals("BINARY", DataTypeMapper.mapToSnowflakeType("varbinary", 128, 0));
        assertEquals("VARCHAR", DataTypeMapper.mapToSnowflakeType("unknown_custom_type", 0, 0));
    }
}
