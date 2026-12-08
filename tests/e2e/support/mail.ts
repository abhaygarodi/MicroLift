import { expect, request } from "@playwright/test";
import { settings } from "./settings";

type Summary = { ID: string; Subject: string; To: { Address: string }[] };

/**
 * The newest link to `path` (such as "/reset-password") in an email to `to`, read from
 * Mailpit. Waits for the email, since the services send it after answering.
 */
export async function linkFromEmail(to: string, path: string, subject?: RegExp): Promise<string> {
  const mail = await request.newContext({ baseURL: settings.mailUrl });
  try {
    let link: string | undefined;
    await expect
      .poll(
        async () => {
          const search = await mail.get("/api/v1/search", { params: { query: `to:"${to}"`, limit: "10" } });
          if (!search.ok()) return undefined;
          const { messages } = (await search.json()) as { messages: Summary[] };
          for (const message of messages) {
            if (subject && !subject.test(message.Subject)) continue;
            const full = await mail.get(`/api/v1/message/${message.ID}`);
            const { Text } = (await full.json()) as { Text: string };
            const found = Text.match(new RegExp(`https?://\\S+${path.replace("/", "\\/")}\\?token=[\\w-]+`));
            if (found) {
              link = found[0];
              return link;
            }
          }
          return undefined;
        },
        { message: `an email to ${to} with a ${path} link`, timeout: 20_000, intervals: [500, 1_000] },
      )
      .toBeTruthy();
    // The link names the site the stack was told about; tests follow it on the site under test.
    const url = new URL(link as string);
    return `${url.pathname}${url.search}`;
  } finally {
    await mail.dispose();
  }
}
