from typing import Annotated

from pydantic import BaseModel, Field, PositiveInt


class OcrPage(BaseModel):
    page: PositiveInt
    text: str


class OcrDocument(BaseModel):
    fileId: PositiveInt
    pages: Annotated[list[OcrPage], Field(min_length=1)]
