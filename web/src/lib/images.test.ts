import { imageSource } from "./images";

const id = "66c73785-2f71-428b-8851-2cc5e1860720";

it("loads media service pictures through this site", () => {
  expect(imageSource(`http://localhost:8080/api/v1/media/files/${id}.png`)).toBe(`/api/v1/media/files/${id}.png`);
  expect(imageSource(`https://api.microlift.example/api/v1/media/files/${id}`)).toBe(`/api/v1/media/files/${id}`);
  expect(imageSource(`/api/v1/media/files/${id}.jpeg`)).toBe(`/api/v1/media/files/${id}.jpeg`);
});

it("ignores anything else", () => {
  expect(imageSource(undefined)).toBeNull();
  expect(imageSource("")).toBeNull();
  expect(imageSource("https://evil.example/cat.png")).toBeNull();
  expect(imageSource(`https://evil.example/api/v1/media/files/${id}/../../x`)).toBeNull();
  expect(imageSource("/uploads/old-v1-image.png")).toBeNull();
});
