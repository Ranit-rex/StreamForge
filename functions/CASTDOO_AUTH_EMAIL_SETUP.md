# CastDoo branded auth email setup

The Firebase callable function `sendCastDooAuthEmail` generates action links with the Firebase Admin SDK and sends responsive CastDoo HTML email through Resend.

## One time provider setup

1. Create or sign in to a Resend account.
2. Add a sending domain that you control and complete its DNS verification in Resend.
3. Create a Resend API key with permission to send email.
4. Choose a sender address on that verified domain, for example `CastDoo <accounts@your-verified-domain>`. Do not use an unverified domain.

## Configure Firebase Functions

From the repository root:

```bash
firebase functions:secrets:set RESEND_API_KEY --project castdoo
```

Paste the Resend API key when Firebase CLI prompts. Then create `functions/.env.castdoo` locally (do not commit it) with:

```dotenv
CASTDOO_FROM_EMAIL="CastDoo <accounts@your-verified-domain>"
```

Replace the example address with the exact sender address verified in Resend.

Deploy the function:

```cd functions
npm install
npm run deploy:auth-mail
```

Firebase CLI will use the project specific parameter file and bind the secret to the function. The existing `publishAppRelease` function remains intact.

## App behavior

- New email/password signup requests a custom verification email.
- An unverified email/password login requests the same branded verification email and shows the confirmation screen.
- Login has a Forgot password action.
- Account settings show Reset password for Firebase email/password accounts.
- Reset and verification messages share the same CastDoo HTML brand template.
- Unknown email addresses receive a generic accepted response to reduce account enumeration.
- Email requests are throttled by normalized email and source IP.

## Important

Email delivery will not work until both `RESEND_API_KEY` and `CASTDOO_FROM_EMAIL` are configured and the sender domain is verified. Do not commit the API key or the local `.env.castdoo` file.
