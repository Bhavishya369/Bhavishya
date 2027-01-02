# Production deployment: whitelist audience isolation

This change keeps the two audience partitions inside one parent channel independent:

- `main`: users currently on that channel's whitelist.
- `open`: users not on that channel's whitelist.

Retention settings, cleanup cooldowns/cursors, stars, message history, status/typing reads and realtime room delivery must remain audience-scoped. The D1 migration is additive and copies the existing channel-wide retention settings into both audiences so the rollout does not silently disable a previously configured policy.

## Required rollout order

1. Review and merge the audience-isolation PR into `main) only after its checks pass.
2. Confirm the staging D1 migration workflow passes. Exercise a channel with both audiences and verify that a user in one audience cannot read, star, or trigger cleanup for the other audience's messages.
3. Before production migration, verify the Cloudflare account and D1 database name/ID in `wrangler.jsonc`. Take/confirm a recoverable D1 backup or Time Travel restore point using the Cloudflare dashboard. Do not export production data into CI logs or artifacts.
4. In GitHub, create the `production` environment, require an authorized reviewer, and add the repository/environment secret `CLOUDFLARE_API_TOKEN` with only the permissions needed to deploy this Worker and apply D1 migrations.
5. Run **Deploy Bhavishya Cloudflare Worker (production)** from the `main` branch and explicitly check `confirm_production`.
6. The workflow lists pending migrations, applies them to the configured production D1 database, deploys the Worker, then requires `/health` to report `database=ready`, `migration=remote-ready`, and `cutover=enabled`.
7. Verify the live app with one whitelisted and one non-whitelisted test account in the same parent channel. Test history, direct message-key reads, reactions, stars, typing, presence, retention settings, and realtime invalidations in both directions.

## Safety notes

- The workflow is manual, main-branch-only, serialized, and protected by the GitHub `production` environment. Configure required reviewers on that environment; merely naming an environment does not itself guarantee approval protection.
- The workflow does not print or store Cloudflare credentials.
- The migration adds audience-specific tables and preserves legacy retention settings in both scopes. Do not delete legacy tables as part of this rollout.
- The Worker health route fails the readiness gate unless every audience-retention table exists.
- GitHub Pages frontend deployment is separate from the Worker deployment and is handled by the repository's Pages workflow after merge.
- Do not declare production complete until the workflow and the two-account live verification both pass.
