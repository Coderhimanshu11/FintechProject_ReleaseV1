'use client';

import { useState } from 'react';
import { isAccountId, useAccount } from '@/lib/account';
import { Alert, Button, Card, Field, TextInput } from './ui';

/**
 * Shown when no account is linked yet. See lib/account.tsx for why this step exists —
 * it disappears the moment the ledger grows a list-by-owner endpoint.
 */
export function LinkAccountPrompt() {
  const { setAccountId } = useAccount();
  const [value, setValue] = useState('');
  const [touched, setTouched] = useState(false);

  const invalid = touched && value.length > 0 && !isAccountId(value);

  return (
    <Card
      title="Link your account"
      description="Enter the ledger account id issued when your account was opened."
    >
      <form
        className="space-y-4"
        onSubmit={(event) => {
          event.preventDefault();
          if (isAccountId(value)) setAccountId(value.trim());
        }}
      >
        <Alert tone="info">
          Your account id is not a secret — every request is still authorised against your
          signed-in session on the server.
        </Alert>
        <Field
          label="Account id"
          hint="A UUID, for example 019fa435-c536-7a4d-b246-52d86978cdb0"
          error={invalid ? 'That does not look like an account id' : undefined}
        >
          {({ id, describedBy }) => (
            <TextInput
              id={id}
              aria-describedby={describedBy}
              value={value}
              onChange={(e) => setValue(e.target.value)}
              onBlur={() => setTouched(true)}
              invalid={invalid}
              spellCheck={false}
              autoFocus
            />
          )}
        </Field>
        <Button type="submit" disabled={!isAccountId(value)}>
          Link account
        </Button>
      </form>
    </Card>
  );
}
