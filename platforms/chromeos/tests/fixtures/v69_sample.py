"""Solar sample module for file recognition tests."""
import math

TAX_RATE = 0.15

class Invoice:
    def __init__(self, customer, amount):
        self.customer = customer
        self.amount = amount

    def total(self):
        return self.amount * (1 + TAX_RATE)

def calculate_tax(amount):
    return round(amount * TAX_RATE, 2)

def main():
    inv = Invoice("Northwind", 200)
    print(inv.total())

if __name__ == "__main__":
    main()
