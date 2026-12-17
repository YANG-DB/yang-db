import importlib

import yangdb


def test_package_imports_with_version():
    assert yangdb.__version__ == "0.18.0.dev0"
    assert "YangDB" in yangdb.__all__ and "AsyncYangDB" in yangdb.__all__


def test_generated_client_module_loads():
    client = importlib.import_module("yangdb._generated.client")
    assert hasattr(client, "AuthenticatedClient")
    assert hasattr(client, "Client")


def test_generated_models_and_api_load():
    models = importlib.import_module("yangdb._generated.models")
    assert hasattr(models, "Error")
    api = importlib.import_module("yangdb._generated.api")
    assert api is not None
