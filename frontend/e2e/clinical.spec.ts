import { admit, expect, otherUser, registerPatient, signIn, sql, test, uniqueName } from "./support";

test.describe("registration", () => {
  // 409: the possible duplicate.
  test.use({ allowHttp: [409] });

  test("the form explains what is missing, and a possible duplicate is shown before a second record is made", async ({ page }) => {
    await signIn(page, "nurse");
    await page.goto("/patients/new");
    await page.getByRole("button", { name: "Register patient" }).click();
    await expect(page.getByText("Enter the given name")).toBeVisible();
    await expect(page.getByText("Choose one")).toBeVisible();
    // Focus goes to the first field with a problem.
    await expect(page.getByLabel("Given name")).toBeFocused();

    const given = uniqueName("Rana");
    const id = await registerPatient(page, { given, family: "Qasem", dob: "1979-03-21" });
    const number = sql(`select hospital_number from patient where id = '${id}'`);
    await expect(page.getByText(number, { exact: true })).toBeVisible();

    // The same name and date of birth again: the server answers with the existing hospital number.
    await page.goto("/patients/new");
    await page.getByLabel("Given name").fill(given);
    await page.getByLabel("Family name").fill("Qasem");
    await page.getByLabel("Date of birth").fill("1979-03-21");
    await page.getByLabel("Sex").selectOption("FEMALE");
    await page.getByRole("button", { name: "Register patient" }).click();
    const warning = page.getByRole("alert").filter({ hasText: "This patient may already be registered" });
    await expect(warning).toBeVisible();
    await expect(warning.getByRole("link", { name: `${given} Qasem` })).toBeVisible();
    await expect(page.getByRole("button", { name: "Register patient" })).toBeDisabled();
    await warning.getByRole("link", { name: `${given} Qasem` }).click();
    await expect(page).toHaveURL(new RegExp(`/patients/${id}$`));
    expect(sql(`select count(*) from patient where given_name = '${given}'`)).toBe("1");

    // Not admitted yet, so any nurse or doctor can put a registration mistake right.
    await page.getByRole("button", { name: "Correct details" }).click();
    const dialog = page.getByRole("dialog", { name: "Correct patient details" });
    await dialog.getByLabel("Family name").fill("Qassem");
    await dialog.getByRole("button", { name: "Save" }).click();
    await expect(dialog).toBeHidden();
    await expect(page.getByRole("heading", { level: 1, name: `${given} Qassem` })).toBeVisible();
    expect(sql(`select family_name from patient where id = '${id}'`)).toBe("Qassem");
  });
});

test("a doctor admits, orders, transfers and discharges, and the bed board follows each step", async ({ page }) => {
  await signIn(page, "doctor");
  const given = uniqueName("Omar");
  const patientId = await registerPatient(page, { given, family: "Nasser", sex: "MALE", dob: "1961-11-02" });

  // Admit to a chosen free bed.
  const freeBed = sql(
    "select b.label from bed b join room r on r.id = b.room_id join ward w on w.id = r.ward_id " +
      "where w.code = 'MED' and b.out_of_service_reason is null " +
      "and not exists (select 1 from bed_stay s where s.bed_id = b.id and s.ended_at is null) order by b.label limit 1",
  );
  const admissionId = await admit(page, { id: patientId }, { bed: freeBed });
  await expect(page.getByRole("heading", { level: 1, name: `${given} Nasser` })).toBeVisible();
  await expect(page.getByText(`MED · bed ${freeBed}`).first()).toBeVisible();

  await page.goto("/beds");
  await expect(page.getByTestId(`bed-${freeBed}`)).toContainText(`${given} Nasser`);

  // Order an urgent procedure; it appears on the admission and on the ward's worklist.
  await page.goto(`/admissions/${admissionId}`);
  await page.getByRole("button", { name: "Order procedure" }).click();
  let dialog = page.getByRole("dialog", { name: "Order a procedure" });
  await dialog.getByLabel("Procedure").selectOption({ label: "Chest X-ray (XRAY-CHEST)" });
  await dialog.getByRole("radio", { name: /Urgent/ }).check();
  await dialog.getByLabel("Instructions for the ward").fill("Portable film, patient on oxygen");
  await dialog.getByRole("button", { name: "Place order" }).click();
  await expect(dialog).toBeHidden();
  const orders = page.getByRole("table").filter({ hasText: "Chest X-ray" });
  await expect(orders).toContainText("Pending");
  await page.goto("/worklist");
  await expect(page.getByTestId(/^work-/).filter({ hasText: `${given} Nasser` })).toBeVisible();

  // Discharge is blocked while the order is open, and says why.
  await page.goto(`/admissions/${admissionId}`);
  await page.getByRole("button", { name: "Discharge" }).click();
  dialog = page.getByRole("dialog", { name: `Discharge ${given} Nasser` });
  await expect(dialog.getByText("1 procedure is still pending")).toBeVisible();
  await expect(dialog.getByRole("button", { name: "Discharge" })).toBeDisabled();
  await dialog.getByRole("button", { name: "Cancel" }).click();

  // Transfer to the surgical ward.
  await page.getByRole("button", { name: "Transfer" }).click();
  dialog = page.getByRole("dialog", { name: `Transfer ${given} Nasser` });
  const ward = dialog.getByLabel("Ward");
  await ward.selectOption((await ward.locator("option", { hasText: "General Surgery" }).getAttribute("value"))!);
  await dialog.getByLabel("Reason").fill("Surgical review");
  await dialog.getByRole("button", { name: "Transfer" }).click();
  await expect(dialog).toBeHidden();
  await expect(page.getByText(/SURG · bed S-\d/).first()).toBeVisible();
  await page.goto("/beds");
  await expect(page.getByTestId(`bed-${freeBed}`)).toContainText("Available");

  // Discharge, cancelling the open order with it; the bed is free at once.
  await page.goto(`/admissions/${admissionId}`);
  const surgicalBed = (await page.getByText(/SURG · bed S-\d/).first().textContent())!.match(/S-\d+/)![0];
  await page.getByRole("button", { name: "Discharge" }).click();
  dialog = page.getByRole("dialog", { name: `Discharge ${given} Nasser` });
  await dialog.getByLabel("Cancel the pending procedures as part of this discharge").check();
  await dialog.getByRole("radio", { name: "Home" }).check();
  await dialog.getByRole("button", { name: "Discharge" }).click();
  await expect(page).toHaveURL(new RegExp(`/patients/${patientId}$`));
  await expect(page.getByText(`Bed ${surgicalBed} on SURG is available again`)).toBeVisible();
  await page.goto("/beds");
  await expect(page.getByTestId(`bed-${surgicalBed}`)).toContainText("Available");
  expect(sql(`select status from procedure_order where admission_id = '${admissionId}'`)).toBe("CANCELLED");
});

test("a nurse works the worklist: the most urgent first, recorded as done with a note", async ({ page, browser }) => {
  // A doctor orders a STAT procedure for an existing patient on the nurse's ward.
  const doctor = await otherUser(browser, "doctor");
  const given = uniqueName("Huda");
  const patientId = await registerPatient(doctor.page, { given, family: "Saadeh" });
  const admissionId = await admit(doctor.page, { id: patientId }, { ward: "General Medicine" });
  await doctor.page.getByRole("button", { name: "Order procedure" }).click();
  const order = doctor.page.getByRole("dialog", { name: "Order a procedure" });
  await order.getByLabel("Procedure").selectOption({ label: "12-lead ECG (ECG-12)" });
  await order.getByRole("radio", { name: /STAT/ }).check();
  await order.getByRole("button", { name: "Place order" }).click();
  await expect(order).toBeHidden();
  await doctor.close();

  await signIn(page, "nurse");
  await page.goto("/worklist");
  const first = page.getByRole("listitem").filter({ hasText: "12-lead ECG" }).filter({ hasText: `${given} Saadeh` });
  await expect(first).toBeVisible();
  // STAT orders are due now, so they head the list.
  await expect(page.locator(".work-item").first()).toContainText(`${given} Saadeh`);
  await first.getByRole("button", { name: /Record 12-lead ECG for .* as done/ }).click();
  const dialog = page.getByRole("dialog", { name: "Record 12-lead ECG as done" });
  await dialog.getByLabel("Outcome note").fill("Sinus rhythm, copy to the doctor");
  await dialog.getByRole("button", { name: "Record as done" }).click();
  await expect(dialog).toBeHidden();
  await expect(first).toHaveCount(0);

  await page.goto(`/admissions/${admissionId}`);
  await expect(page.getByText("Outcome: Sinus rhythm, copy to the doctor")).toBeVisible();
  await expect(page.getByRole("table")).toContainText("Nadia Barakat");
});
