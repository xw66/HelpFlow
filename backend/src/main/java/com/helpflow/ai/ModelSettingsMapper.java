package com.helpflow.ai;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ModelSettingsMapper {
    @Select("""
            SELECT provider, base_url, chat_model, encrypted_key
              FROM tenant_model_settings WHERE tenant_id = #{tenant}
            """)
    Settings find(long tenant);

    @Select("SELECT id FROM sys_tenant WHERE id = #{tenant} FOR UPDATE")
    long lockTenant(long tenant);

    @Insert("""
            INSERT INTO tenant_model_settings (tenant_id, provider, base_url, chat_model, encrypted_key)
            VALUES (#{tenant}, #{settings.provider}, #{settings.baseUrl}, #{settings.chatModel}, #{settings.encryptedKey}) AS incoming
            ON DUPLICATE KEY UPDATE provider = incoming.provider, base_url = incoming.base_url,
                chat_model = incoming.chat_model, encrypted_key = incoming.encrypted_key
            """)
    void save(long tenant, Settings settings);

    @Delete("DELETE FROM tenant_model_settings WHERE tenant_id = #{tenant}")
    void delete(long tenant);

    record Settings(String provider, String baseUrl, String chatModel, String encryptedKey) {}
}
