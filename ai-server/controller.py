from fastapi import APIRouter

from service import get_health


router = APIRouter()


@router.get("/health")
def health() -> dict[str, str]:
    return get_health()
