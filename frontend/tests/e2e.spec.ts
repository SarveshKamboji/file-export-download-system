
import { gunzipSync } from 'fflate';
import { expect, test } from '@playwright/test';
import { readFile } from 'node:fs/promises';

const ADMIN_USER = process.env.E2E_ADMIN_USER || 'demo-user';
const ADMIN_PASS = process.env.E2E_ADMIN_PASS || 'Admin@12345';

test.describe('File Export / Download E2E', () => {
  test('configure definition, preview, generate export, download CSV and filter history', async ({
    page,
  }) => {
    const defName = `E2E Overdue ${Date.now()}`;

    // 1. Login
    await page.goto('/login');

    await page.getByLabel('Username').fill(ADMIN_USER);
    await page.getByLabel('Password').fill(ADMIN_PASS);

    const responsePromise = page.waitForResponse(
      response => response.url().includes('/api/auth/login')
    );

    await page.getByRole('button', { name: 'Sign in' }).click();

    const response = await responsePromise;
    expect(response.status()).toBe(200);

    await expect(
      page.getByRole('link', { name: 'Export Definitions' })
    ).toBeVisible();

    // 2. Create export definition
    await page.getByRole('link', { name: 'Export Definitions' }).click();

    await expect(
      page.getByRole('heading', { name: 'Export Definitions' })
    ).toBeVisible();

    const newDefinitionButton = page.getByRole('button', {
      name: '+ New Definition',
      exact: true,
    }).first();

    await expect(newDefinitionButton).toBeVisible();
    await newDefinitionButton.click();

    await page.getByLabel('Definition Name').fill(defName);

    await page.getByRole('button', {
      name: 'OVERDUE',
      exact: true,
    }).click();

    await page.getByRole('button', {
      name: 'Create Definition',
    }).click();

    await expect(
      page.getByText(`Saved definition "${defName}".`)
    ).toBeVisible();

    // 3. Preview 10 rows
    await page.getByRole('button', {
      name: 'Preview (10 rows)',
    }).click();

    await expect(
      page.getByRole('heading', { name: /10-Row Preview/ })
    ).toBeVisible();

    // 4. Generate export
    await page.getByRole('link', { name: 'Run Export' }).click();

    await expect(
      page.getByRole('heading', { name: 'Generate Export Now' })
    ).toBeVisible();

    await page.getByRole('button', {
      name: 'Start Export',
    }).click();

    const jobHeading = page.getByRole('heading', {
      name: /Export Job #/,
    });

    await expect(jobHeading).toBeVisible();

    const jobHeadingText = await jobHeading.textContent();
    const jobId = jobHeadingText?.match(/#(\d+)/)?.[1];

    expect(jobId).toBeTruthy();

    // 5. Wait until export is READY
    await expect(
      page.locator('.badge-ready')
    ).toBeVisible({ timeout: 120_000 });

    // 6. Verify GZIP-compressed CSV download
    const downloadButton = page.getByRole('button', {
      name: 'Download CSV',
    });

    await expect(downloadButton).toBeVisible();

    const [download] = await Promise.all([
      page.waitForEvent('download'),
      downloadButton.click(),
    ]);

    const filename = download.suggestedFilename();

    expect(filename).toMatch(/\.csv\.gz$/i);

    const failure = await download.failure();
    expect(failure).toBeNull();

    const filePath = await download.path();
    expect(filePath).not.toBeNull();

    const compressedContent = await readFile(filePath!);

    // Diagnose downloaded file
    console.log('Downloaded file:', filename);
    console.log('Downloaded file size:', compressedContent.length);
    console.log(
      'First 4 bytes:',
      compressedContent.subarray(0, 4).toString('hex')
    );

    // Validate non-empty GZIP file
    expect(
      compressedContent.length,
      'Downloaded export file is empty or too small'
    ).toBeGreaterThan(18);

    // GZIP magic bytes: 1f 8b
    expect(
      compressedContent[0],
      'Invalid GZIP signature: first byte should be 0x1f'
    ).toBe(0x1f);

    expect(
      compressedContent[1],
      'Invalid GZIP signature: second byte should be 0x8b'
    ).toBe(0x8b);

    // Decompress GZIP data
    let csvContent: string;

    try {
      const csvBytes = gunzipSync(compressedContent);
      csvContent = new TextDecoder().decode(csvBytes);
    } catch (error) {
      console.error('GZIP decompression failed:', error);
      throw error;
    }

    // Verify CSV content
    const csvLines = csvContent
      .replace(/^\uFEFF/, '')
      .split(/\r?\n/)
      .filter(line => line.trim().length > 0);

    expect(csvLines.length).toBeGreaterThan(1);

    const header = csvLines[0];

    expect(header.trim().length).toBeGreaterThan(0);

    console.log('CSV header:', header);
    console.log('CSV records:', csvLines.length - 1);

    // 7. Verify export history
    await page.getByRole('link', {
      name: 'View in History',
    }).click();

    await expect(
      page.getByRole('heading', { name: 'Export History' })
    ).toBeVisible();

    const jobCell = page
      .locator('td[data-label="ID"]')
      .getByText(`#${jobId}`, { exact: true });


    // 8. Test READY filter
    await page.getByLabel('Filter by status').selectOption('READY');

    await expect(jobCell).toBeVisible();

    // 9. Test date range filter
    const formatDate = (date: Date) => {
      const year = date.getFullYear();
      const month = String(date.getMonth() + 1).padStart(2, '0');
      const day = String(date.getDate()).padStart(2, '0');

      return `${year}-${month}-${day}`;
    };

    const yesterday = new Date();
    yesterday.setDate(yesterday.getDate() - 1);

    const tomorrow = new Date();
    tomorrow.setDate(tomorrow.getDate() + 1);

    await page.getByLabel('From date').fill(formatDate(yesterday));
    await page.getByLabel('To date').fill(formatDate(tomorrow));

    await expect(jobCell).toBeVisible({ timeout: 15_000 });

    // 10. Test FAILED filter
    await page.getByLabel('Filter by status').selectOption('FAILED');

    await expect(jobCell).toHaveCount(0);

    // 11. Clear filters
    await page.getByRole('button', {
      name: 'Clear Filters',
    }).click();

    await expect(jobCell).toBeVisible();
  });
});
