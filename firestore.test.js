const { test, describe, before, after, beforeEach } = require('node:test');
const assert = require('node:assert/strict');
const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds
} = require('@firebase/rules-unit-testing');
const { readFileSync } = require('node:fs');

let testEnv;

function validReportPayload(userId = 'alice_uid') {
  return {
    userId,
    reportTitle: 'PulseNet ISP Evidence PDF — Mumbai Edge',
    reportCategory: 'AI_COPILOT_AUDIT',
    downloadMbps: 245.6,
    uploadMbps: 92.4,
    latencyMs: 14.2,
    healthGrade: 'A',
    summaryMarkdown: 'Primary bottleneck: None. Grade A symmetric fiber link with zero bufferbloat.',
    integrityHmacHex: 'a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90',
    redactedMode: true,
    createdAt: new Date(Date.now() - 1000)
  };
}

describe('PulseNet Firestore Security Rules — PDF Evidence Cloud Vault', () => {
  before(async () => {
    testEnv = await initializeTestEnvironment({
      projectId: 'demo-pulsenet-firestore-test',
      firestore: {
        rules: readFileSync('firestore.rules', 'utf8'),
        host: '127.0.0.1',
        port: 8085
      }
    });
  });

  after(async () => {
    if (testEnv) {
      await testEnv.cleanup();
    }
  });

  beforeEach(async () => {
    await testEnv.clearFirestore();
  });

  test('denies unauthenticated read and write to PDF reports', async () => {
    const unauthedDb = testEnv.unauthenticatedContext().firestore();
    const reportRef = unauthedDb.doc('users/alice_uid/pdf_reports/rep_001');

    await assertFails(reportRef.set(validReportPayload('alice_uid')));
    await assertFails(reportRef.get());
  });

  test('allows authenticated owner to create, read, update (preserving immutable fields), and delete their PDF report', async () => {
    const aliceDb = testEnv.authenticatedContext('alice_uid').firestore();
    const reportRef = aliceDb.doc('users/alice_uid/pdf_reports/rep_001');
    const initial = validReportPayload('alice_uid');

    await assertSucceeds(reportRef.set(initial));
    const snap = await assertSucceeds(reportRef.get());
    assert.equal(snap.exists, true);

    await assertSucceeds(
      reportRef.update({
        ...initial,
        reportTitle: 'Updated Title After ISP Ticket #9042'
      })
    );

    await assertSucceeds(reportRef.delete());
  });

  test('denies cross-user read, create, update, and delete on another user vault', async () => {
    const aliceDb = testEnv.authenticatedContext('alice_uid').firestore();
    const bobDb = testEnv.authenticatedContext('bob_uid').firestore();
    const aliceReportOnAlice = aliceDb.doc('users/alice_uid/pdf_reports/rep_001');
    await assertSucceeds(aliceReportOnAlice.set(validReportPayload('alice_uid')));

    const aliceReportAsBob = bobDb.doc('users/alice_uid/pdf_reports/rep_001');
    await assertFails(aliceReportAsBob.get());
    await assertFails(aliceReportAsBob.set(validReportPayload('bob_uid')));
    await assertFails(aliceReportAsBob.delete());
  });

  test('rejects invalid schema payloads (extra fields, bad category, bad HMAC length, negative speed)', async () => {
    const aliceDb = testEnv.authenticatedContext('alice_uid').firestore();

    // Extra field ('id' or arbitrary field)
    await assertFails(
      aliceDb.doc('users/alice_uid/pdf_reports/rep_bad_extra').set({
        ...validReportPayload('alice_uid'),
        id: 'rep_bad_extra'
      })
    );

    // Invalid category
    await assertFails(
      aliceDb.doc('users/alice_uid/pdf_reports/rep_bad_cat').set({
        ...validReportPayload('alice_uid'),
        reportCategory: 'UNKNOWN_TYPE'
      })
    );

    // Invalid HMAC length (not 64 chars)
    await assertFails(
      aliceDb.doc('users/alice_uid/pdf_reports/rep_bad_hmac').set({
        ...validReportPayload('alice_uid'),
        integrityHmacHex: 'deadbeef'
      })
    );

    // Negative downloadMbps
    await assertFails(
      aliceDb.doc('users/alice_uid/pdf_reports/rep_bad_speed').set({
        ...validReportPayload('alice_uid'),
        downloadMbps: -5.0
      })
    );
  });

  test('rejects mutating immutable fields (userId, createdAt, integrityHmacHex) on update', async () => {
    const aliceDb = testEnv.authenticatedContext('alice_uid').firestore();
    const reportRef = aliceDb.doc('users/alice_uid/pdf_reports/rep_immutable');
    const initial = validReportPayload('alice_uid');
    await assertSucceeds(reportRef.set(initial));

    await assertFails(
      reportRef.update({
        ...initial,
        integrityHmacHex: '0000000000000000000000000000000000000000000000000000000000000000'
      })
    );
  });

  test('allows authenticated owner to list and bulk-delete all their PDF reports while denying cross-user collection access', async () => {
    const aliceDb = testEnv.authenticatedContext('alice_uid').firestore();
    const bobDb = testEnv.authenticatedContext('bob_uid').firestore();
    const aliceCol = aliceDb.collection('users/alice_uid/pdf_reports');

    await assertSucceeds(aliceCol.doc('rep_bulk_1').set(validReportPayload('alice_uid')));
    await assertSucceeds(aliceCol.doc('rep_bulk_2').set(validReportPayload('alice_uid')));

    // Cross-user list on Alice's vault MUST fail
    await assertFails(bobDb.collection('users/alice_uid/pdf_reports').get());

    // Owner lists and deletes all documents in their own vault
    const snap = await assertSucceeds(aliceCol.get());
    assert.equal(snap.size, 2);
    for (const doc of snap.docs) {
      await assertSucceeds(doc.ref.delete());
    }

    const afterSnap = await assertSucceeds(aliceCol.get());
    assert.equal(afterSnap.size, 0);
  });
});

