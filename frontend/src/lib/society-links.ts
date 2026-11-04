/** Society links open external pages; only credential-free HTTP(S) URLs are allowed. */
export function isSocietyLinkUrl(value: string) {
  if (!/^https?:\/\//i.test(value) || /[\s\\]/.test(value)) return false;
  try {
    const url = new URL(value);
    return (
      (url.protocol === "https:" || url.protocol === "http:") &&
      url.hostname !== "" &&
      (url.port === "" || Number(url.port) > 0) &&
      !value.split(/[/?#]/)[2]?.includes("@") &&
      url.username === "" &&
      url.password === ""
    );
  } catch {
    return false;
  }
}
