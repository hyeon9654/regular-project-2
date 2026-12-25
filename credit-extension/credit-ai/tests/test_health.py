import unittest

from fastapi.testclient import TestClient

from credit_ai.app import app


class HealthTest(unittest.TestCase):
    def test_liveness_has_no_model_or_worker_claim(self):
        with TestClient(app) as client:
            response = client.get("/health")
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.json()["model"], "NOT_IMPLEMENTED")
        self.assertEqual(response.json()["workers"], "DISABLED")

    def test_no_prediction_endpoint_exists(self):
        with TestClient(app) as client:
            response = client.post("/predict", json={})
        self.assertEqual(response.status_code, 404)


if __name__ == "__main__":
    unittest.main()
