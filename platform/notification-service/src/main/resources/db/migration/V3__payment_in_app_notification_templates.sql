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
    'payment.completed',
    1,
    'IN_APP',
    'en',
    NULL,
    'Your payment of {{amount}} {{currency}} has completed successfully.',
    'TRANSACTIONAL'
),
(
    'payment.failed',
    1,
    'IN_APP',
    'en',
    NULL,
    'Your payment of {{amount}} {{currency}} could not be completed. Reason: {{reason}}.',
    'TRANSACTIONAL'
);