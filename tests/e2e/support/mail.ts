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

/** The text of the newest email to `to` whose subject matches, read from Mailpit. Waits for it. */
export async function emailText(to: string, subject: RegExp): Promise<string> {
  const mail = await request.newContext({ baseURL: settings.mailUrl });
  try {
    let text: string | undefined;
    await expect
      .poll(
        async () => {
          const search = await mail.get("/api/v1/search", { params: { query: `to:"${to}"`, limit: "10" } });
          if (!search.ok()) return undefined;
          const { messages } = (await search.json()) as { messages: Summary[] };
          const found = messages.find((message) => subject.test(message.Subject));
          if (!found) return undefined;
          const full = await mail.get(`/api/v1/message/${found.ID}`);
          text = ((await full.json()) as { Text: string }).Text;
          return text;
        },
        { message: `an email to ${to} with the subject ${subject}`, timeout: 20_000, intervals: [500, 1_000] },
      )
      .toBeTruthy();
    return text as string;
  } finally {
    await mail.dispose();
  }
}
