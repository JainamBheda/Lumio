-- Explicit account linking also accepts LinkedIn. Sign-in identities (external_identities) already accept any provider.

ALTER TABLE oidc_link_requests
    DROP CONSTRAINT oidc_link_requests_provider_check,
    ADD CONSTRAINT oidc_link_requests_provider_check CHECK (provider IN ('google', 'linkedin'));
