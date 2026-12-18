INSERT INTO templates (
    template_key,
    version,
    channel,
    locale,
    subject,
    body,
    category
)
VALUES
(
    'customer.kyc_verified',
    1,
    'EMAIL',
    'en',
    'Identity verification complete',
    'Your identity verification is complete. Your account is now fully active.',
    'TRANSACTIONAL'
),
(
    'customer.kyc_verified',
    1,
    'IN_APP',
    'en',
    NULL,
    'Your identity verification is complete. Your account is now fully active.',
    'TRANSACTIONAL'
);