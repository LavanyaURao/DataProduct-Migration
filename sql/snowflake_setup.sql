-- ============================================================================
-- Snowflake Prerequisite Setup Script for DataProduct-Migration
-- Run once as ACCOUNTADMIN / SYSADMIN before executing the migration pipeline.
-- ============================================================================

-- 1. Create Warehouse, Database, and Schema
USE ROLE SYSADMIN;

CREATE WAREHOUSE IF NOT EXISTS COMPUTE_WH
    WAREHOUSE_SIZE = 'XSMALL'
    AUTO_SUSPEND = 60
    AUTO_RESUME = TRUE;

CREATE DATABASE IF NOT EXISTS DATA_PRODUCT_MIGRATION;
CREATE SCHEMA IF NOT EXISTS DATA_PRODUCT_MIGRATION.MIGRATION;

USE WAREHOUSE COMPUTE_WH;
USE DATABASE DATA_PRODUCT_MIGRATION;
USE SCHEMA MIGRATION;

-- 2. Create Storage Integration pointing to Azure Data Lake Storage Gen2
-- (Requires ACCOUNTADMIN; replace tenant ID and storage account/container)
USE ROLE ACCOUNTADMIN;

CREATE STORAGE INTEGRATION IF NOT EXISTS azure_migration_integration
    TYPE = EXTERNAL_STAGE
    STORAGE_PROVIDER = 'AZURE'
    ENABLED = TRUE
    AZURE_TENANT_ID = '<your-azure-tenant-id>'
    STORAGE_ALLOWED_LOCATIONS = ('azure://<storage-account>.blob.core.windows.net/<container>/');

-- Inspect AZURE_CONSENT_URL and AZURE_MULTI_TENANT_APP_NAME to grant
-- "Storage Blob Data Contributor" in Azure Portal:
-- DESC STORAGE INTEGRATION azure_migration_integration;

GRANT USAGE ON INTEGRATION azure_migration_integration TO ROLE SYSADMIN;

-- 3. Create RFC 4180 GZIP CSV File Format and External Stage
USE ROLE SYSADMIN;
USE DATABASE DATA_PRODUCT_MIGRATION;
USE SCHEMA MIGRATION;

CREATE OR REPLACE FILE FORMAT csv_gzip_format
    TYPE = 'CSV'
    COMPRESSION = 'GZIP'
    FIELD_DELIMITER = ','
    SKIP_HEADER = 1
    FIELD_OPTIONALLY_ENCLOSED_BY = '"'
    ESCAPE_UNENCLOSED_FIELD = NONE
    NULL_IF = ('', 'NULL')
    EMPTY_FIELD_AS_NULL = TRUE
    TRIM_SPACE = FALSE;

CREATE OR REPLACE STAGE migration_stage
    URL = 'azure://<storage-account>.blob.core.windows.net/<container>/'
    STORAGE_INTEGRATION = azure_migration_integration
    FILE_FORMAT = csv_gzip_format;

-- Verify stage connectivity
-- LIST @migration_stage;
