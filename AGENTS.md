# Git workflow

- Use `origin/dev` as the base for feature and fix work.
- Target every feature, fix and integration MR at `dev`. Pass `--target-branch dev` explicitly when creating an MR.
- Keep `main` for reviewed demo releases through an MR from `dev` to `main`.
- If changes have landed only on `main`, bring them back into `dev` through a reviewed integration MR. Preserve the existing history.
- Use a Jira-key branch and commit messages, passing CI and peer review before merge. Do not push directly to `dev` or `main`.
- Do not rename an existing branch unless the user explicitly requests it.
