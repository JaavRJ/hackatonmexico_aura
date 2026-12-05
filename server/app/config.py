from functools import lru_cache
from pathlib import Path

from pydantic_settings import BaseSettings, SettingsConfigDict

SERVER_DIR = Path(__file__).resolve().parent.parent


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=SERVER_DIR / ".env", extra="ignore")

    PEY_API_KEY: str = ""
    PEY_WEBHOOK_SECRET: str = ""
    PEY_BASE_URL: str = "https://api.pey.mx"
    PUBLIC_BASE_URL: str = "http://localhost:8000"
    DATABASE_URL: str = f"sqlite:///{SERVER_DIR / 'aura.db'}"


@lru_cache
def get_settings() -> Settings:
    return Settings()
